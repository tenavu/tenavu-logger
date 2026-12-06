/*
 * Builds the rules from the layers: packs, company policies, the application policy and the
 * environment properties. Why: any file that cannot be loaded must stop the deployment, so
 * nothing partial is ever returned.
 */
package com.tenavu.logger.internal.policy;

import com.tenavu.logger.internal.policy.Rules.Action;
import com.tenavu.logger.internal.policy.Rules.DataClass;
import com.tenavu.logger.internal.policy.Rules.FieldRule;
import com.tenavu.logger.internal.policy.Rules.PathRule;

import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/** Contract section 2, "Layers", "How layers combine", "Packs" and "Company packs". One use only. */
final class PolicyLoader {

  private static final String APPLICATION_POLICY = "tenavu/policy.yaml";
  private static final String COMPANY_POLICIES = "tenavu/policies/";
  private static final String COMPANY_PACKS = "tenavu/packs/";
  /** Read through this class, never through the application's classpath (design D9). */
  private static final String SHIPPED_PACKS = "/com/tenavu/logger/packs/";
  static final Set<String> SHIPPED = Set.of("uk");
  private static final String YAML = ".yaml";

  private static final String MODE_PROPERTY = "tenavu.policy.mode";
  private static final String HASH_KEY_PROPERTY = "tenavu.policy.hash_key";

  private static final Pattern NAME = Pattern.compile("^[a-z][a-z0-9-]*\\z");
  private static final Pattern DETECTOR_ID = Pattern.compile("^[a-z][a-z0-9_]*\\z");
  private static final Pattern FIELD_PATH =
      Pattern.compile("^(content|payload)(\\.([A-Za-z0-9_\\-]+|\\*)(\\[\\])?)+\\z");
  private static final Set<String> MODES = Set.of("default", "strict");
  private static final Set<String> CLASSES = Set.of("secret", "pci", "personal");
  private static final Set<String> PCI_ACTIONS = Set.of("last4", "redact", "remove");
  private static final Set<String> PERSONAL_ACTIONS = Set.of("redact", "hash", "remove");
  private static final Set<String> ACTIONS = Set.of("remove", "redact", "last4", "hash");
  private static final Set<String> NEUTRAL = Set.of("email", "iban", "phone_e164", "ip_address");

  private final ClassLoader classpath;
  private final Function<String, Optional<String>> properties;

  private final Set<String> loadedPolicies = new LinkedHashSet<>();
  private final Deque<String> loading = new ArrayDeque<>();
  private final Set<String> packs = new LinkedHashSet<>();
  private boolean strict;
  private Action pciAction = Action.LAST4;
  private Action personalAction = Action.REDACT;
  private final Map<String, Boolean> detectorSwitches = new LinkedHashMap<>();
  private final Map<String, FieldRule> fieldRules = new LinkedHashMap<>();
  private final Map<String, PathRule> pathRules = new LinkedHashMap<>();
  private final Set<String> allowedNames = new LinkedHashSet<>();
  private final Set<String> allowedPaths = new LinkedHashSet<>();

  PolicyLoader(ClassLoader classpath, Function<String, Optional<String>> properties) {
    this.classpath = classpath;
    this.properties = properties;
  }

  Rules load() {
    rejectShadowedPacks();
    URL application = classpath.getResource(APPLICATION_POLICY);
    if (application != null) {
      policy(application);
    }

    List<Detector> packDetectors = new ArrayList<>();
    Map<String, FieldRule> packNames = new LinkedHashMap<>();
    for (String pack : packs) {
      pack(pack, packDetectors, packNames);
    }

    // Environment properties win over every file.
    Optional<String> mode = properties.apply(MODE_PROPERTY);
    if (mode.isPresent()) {
      if (!MODES.contains(mode.get())) {
        throw new PolicyException(MODE_PROPERTY + " must be default or strict");
      }
      strict = mode.get().equals("strict");
    }
    byte[] hashKey = properties.apply(HASH_KEY_PROPERTY)
        .filter(key -> !key.isEmpty())
        .map(key -> key.getBytes(StandardCharsets.UTF_8))
        .orElse(null);

    Set<String> neutralOn = new LinkedHashSet<>(NEUTRAL);
    detectorSwitches.forEach((id, on) -> {
      if (!on) {
        neutralOn.remove(id);
      }
    });
    return new Rules(strict, pciAction, personalAction, Set.copyOf(neutralOn),
        List.copyOf(packDetectors), List.copyOf(pathRules.values()), Map.copyOf(fieldRules),
        Map.copyOf(packNames), Set.copyOf(allowedNames),
        allowedPaths.stream().map(PathPattern::parse).toList(), hashKey);
  }

  /** A file with a shipped pack's name stops the load, listed or not. */
  private void rejectShadowedPacks() {
    for (String name : SHIPPED) {
      URL shadow = classpath.getResource(COMPANY_PACKS + name + YAML);
      if (shadow != null) {
        throw new PolicyException("The pack '" + name + "' ships with tenavu and cannot be replaced: " + shadow);
      }
    }
  }

  private URL required(String resource) {
    URL url = classpath.getResource(resource);
    if (url == null) {
      throw new PolicyException("Not found on the classpath: " + resource);
    }
    return url;
  }

  // ---- policies ----

  /**
   * Reads one policy, loads what it extends first and then applies it, so each policy is applied
   * once, at its first position in a depth-first walk.
   */
  private void policy(URL url) {
    PolicyFile.Document document = PolicyFile.read(url);
    PolicyFile file = document.file();
    Map<?, ?> root = document.root();
    file.keys(root, "the policy",
        Set.of("tenavu_policy", "extends", "packs", "mode", "classes", "fields", "allow", "detectors"),
        "tenavu_policy");
    file.formatOne(root.get("tenavu_policy"), "tenavu_policy");

    if (root.containsKey("extends")) {
      for (String parent : file.strings(root.get("extends"), "extends", NAME)) {
        extend(parent);
      }
    }
    if (root.containsKey("packs")) {
      packs.addAll(file.strings(root.get("packs"), "packs", NAME));
    }
    if (root.containsKey("mode")) {
      strict = file.oneOf(root.get("mode"), "mode", MODES).equals("strict");
    }
    if (root.containsKey("classes")) {
      classes(file, file.object(root.get("classes"), "classes"));
    }
    if (root.containsKey("fields")) {
      for (Object field : file.array(root.get("fields"), "fields")) {
        field(file, file.object(field, "a field"));
      }
    }
    if (root.containsKey("allow")) {
      for (String entry : file.strings(root.get("allow"), "allow", null)) {
        if (entry.startsWith("content.") || entry.startsWith("payload.")) {
          allowedPaths.add(entry);
        } else {
          allowedNames.add(Names.normalise(entry));
        }
      }
    }
    if (root.containsKey("detectors")) {
      Map<?, ?> switches = file.object(root.get("detectors"), "detectors");
      file.keys(switches, "detectors", NEUTRAL);
      switches.forEach((id, on) -> detectorSwitches.put((String) id, file.bool(on, "detectors." + id)));
    }
  }

  private void extend(String name) {
    if (loading.contains(name)) {
      throw new PolicyException("Cycle in extends: " + COMPANY_POLICIES + name + YAML);
    }
    if (loadedPolicies.add(name)) {
      loading.push(name);
      policy(required(COMPANY_POLICIES + name + YAML));
      loading.pop();
    }
  }

  private void classes(PolicyFile file, Map<?, ?> classes) {
    file.keys(classes, "classes", Set.of("pci", "personal"));
    if (classes.containsKey("pci")) {
      pciAction = classAction(file, classes.get("pci"), "classes.pci", PCI_ACTIONS, Action.LAST4);
    }
    if (classes.containsKey("personal")) {
      personalAction = classAction(file, classes.get("personal"), "classes.personal", PERSONAL_ACTIONS, Action.REDACT);
    }
  }

  private static Action classAction(PolicyFile file, Object value, String where, Set<String> allowed, Action standard) {
    Map<?, ?> entry = file.object(value, where);
    file.keys(entry, where, Set.of("action"));
    return entry.containsKey("action") ? Action.of(file.oneOf(entry.get("action"), where + ".action", allowed)) : standard;
  }

  private void field(PolicyFile file, Map<?, ?> field) {
    file.keys(field, "a field", Set.of("name", "path", "class", "action"), "class");
    if (field.containsKey("name") == field.containsKey("path")) {
      throw file.invalid("a field needs either 'name' or 'path'");
    }
    DataClass dataClass = DataClass.of(file.oneOf(field.get("class"), "class", CLASSES));
    Action action = null;
    if (field.containsKey("action")) {
      Set<String> allowed = switch (dataClass) {
        case SECRET -> Set.of("remove");
        case PCI -> PCI_ACTIONS;
        case PERSONAL -> PERSONAL_ACTIONS;
      };
      action = Action.of(file.oneOf(file.oneOf(field.get("action"), "action", ACTIONS), "action", allowed));
    }
    FieldRule rule = new FieldRule(dataClass, action);
    if (field.containsKey("name")) {
      String name = file.string(field.get("name"), "name");
      if (name.isEmpty()) {
        throw file.invalid("a field name cannot be empty");
      }
      fieldRules.put(Names.normalise(name), rule);
    } else {
      String path = file.matching(field.get("path"), "path", FIELD_PATH);
      // The later entry with the same path replaces the earlier one and ranks as the latest.
      pathRules.remove(path);
      pathRules.put(path, new PathRule(PathPattern.parse(path), rule));
    }
  }

  // ---- packs ----

  private void pack(String listed, List<Detector> detectors, Map<String, FieldRule> names) {
    boolean shipped = SHIPPED.contains(listed);
    URL url;
    if (shipped) {
      url = PolicyLoader.class.getResource(SHIPPED_PACKS + listed + YAML);
      if (url == null) {
        throw new PolicyException("The shipped pack '" + listed + "' is missing from the jar");
      }
    } else {
      requireCompanyName(listed, listed);
      url = required(COMPANY_PACKS + listed + YAML);
    }

    PolicyFile.Document document = PolicyFile.read(url);
    PolicyFile file = document.file();
    Map<?, ?> root = document.root();
    file.keys(root, "the pack", Set.of("tenavu_pack", "name", "description", "names", "detectors"),
        "tenavu_pack", "name");
    file.formatOne(root.get("tenavu_pack"), "tenavu_pack");
    String name = file.matching(root.get("name"), "name", NAME);
    if (!shipped) {
      if (SHIPPED.contains(name)) {
        throw new PolicyException("A company pack cannot take the name of the shipped pack '" + name + "': " + url);
      }
      requireCompanyName(name, url.toString());
      // Only shipped packs have patterns: they are reviewed with the module. Rejected unread.
      if (root.containsKey("detectors")) {
        throw new PolicyException("A company pack lists field names only; remove 'detectors' from " + url);
      }
    }
    if (root.containsKey("description")) {
      file.string(root.get("description"), "description");
    }
    if (root.containsKey("names")) {
      Map<?, ?> classes = file.object(root.get("names"), "names");
      file.keys(classes, "names", CLASSES);
      classes.forEach((dataClass, list) -> {
        FieldRule rule = new FieldRule(DataClass.of((String) dataClass), null);
        file.strings(list, "names." + dataClass, null).forEach(field -> names.put(Names.normalise(field), rule));
      });
    }
    if (root.containsKey("detectors")) {
      for (Object detector : file.array(root.get("detectors"), "detectors")) {
        detectors.add(detector(file, file.object(detector, "a detector")));
      }
    }
  }

  /** A name without '-' is reserved for the packs that ship with tenavu. */
  private static void requireCompanyName(String name, String pack) {
    if (!name.contains("-")) {
      throw new PolicyException("A company pack's name needs a '-' (like acme-uk); '" + name + "' in " + pack);
    }
  }

  private Detector detector(PolicyFile file, Map<?, ?> detector) {
    file.keys(detector, "a detector", Set.of("id", "class", "regex", "checksum"), "id", "class", "regex");
    String id = file.matching(detector.get("id"), "id", DETECTOR_ID);
    DataClass dataClass = DataClass.of(file.oneOf(detector.get("class"), "class", CLASSES));
    String regex = file.string(detector.get("regex"), "regex");
    if (regex.isEmpty()) {
      throw file.invalid("regex cannot be empty");
    }
    Pattern pattern;
    try {
      pattern = Pattern.compile(regex);
    } catch (PatternSyntaxException e) {
      throw file.invalid("regex of " + id + " does not compile: " + e.getDescription());
    }
    if (Repetitions.unboundedOverAGroup(regex)) {
      throw file.invalid("regex of " + id + " has an unbounded repetition of a group, or turns on comments mode");
    }
    Predicate<String> check = match -> true;
    if (detector.containsKey("checksum")) {
      check = checksum(file, file.object(detector.get("checksum"), "checksum"));
    }
    return new Detector(id, dataClass, text -> true, check, List.of(pattern));
  }

  private Predicate<String> checksum(PolicyFile file, Map<?, ?> checksum) {
    file.keys(checksum, "checksum", Set.of("algorithm", "weights"), "algorithm");
    String algorithm = file.oneOf(checksum.get("algorithm"), "algorithm", Set.of("luhn", "mod97", "mod11"));
    if (checksum.containsKey("weights") != algorithm.equals("mod11")) {
      throw file.invalid("weights belong to mod11, and mod11 needs them");
    }
    return switch (algorithm) {
      case "luhn" -> match -> Checksums.luhn(Checksums.digits(match));
      case "mod97" -> Checksums::mod97;
      default -> {
        List<Integer> weights = file.array(checksum.get("weights"), "weights").stream()
            .map(weight -> file.positive(weight, "weights"))
            .toList();
        if (weights.isEmpty()) {
          throw file.invalid("weights cannot be empty");
        }
        yield Checksums.mod11(weights);
      }
    };
  }
}
