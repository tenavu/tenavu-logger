/*
 * Finds the operation a log-request scope wraps (design.md, "Finding the connector of the
 * scope"), and whether it wraps more than one operation of the contract's connectors. Why: plain Java over the public ComponentLocation interface, so the order and the
 * namespaces are tested without a runtime. What can go wrong: nothing is thrown for a scope that
 * wraps no connector; the caller catches anything the runtime's locations throw.
 */
package com.tenavu.logger;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

import org.mule.runtime.api.component.TypedComponentIdentifier;
import org.mule.runtime.api.component.location.ComponentLocation;

/** The first connector operation inside a scope. */
final class Wrapped {

  /** Processors of the runtime and of this extension are not the call. */
  private static final Set<String> NOT_A_CONNECTOR = Set.of("mule", "ee", "tenavu-logger");

  private Wrapped() {
  }

  /**
   * The first operation under {@code scopePath}, depth first by the numeric indexes of its path,
   * whose namespace is a connector's; {@link CallFields.Target#NONE} when there is none. What an
   * error handler inside the scope runs is not part of the call, and does not count as another
   * operation.
   */
  static CallFields.Target find(String scopePath, List<ComponentLocation> all) {
    String prefix = scopePath + "/";
    List<Candidate> candidates = new ArrayList<>();
    for (ComponentLocation location : all) {
      String path = location.getLocation();
      if (path == null || !path.startsWith(prefix)) {
        continue;
      }
      TypedComponentIdentifier component = location.getComponentIdentifier();
      if (component == null || component.getType() != TypedComponentIdentifier.ComponentType.OPERATION
          || NOT_A_CONNECTOR.contains(component.getIdentifier().getNamespace())) {
        continue;
      }
      List<Integer> order = order(path.substring(prefix.length()));
      if (order != null) {
        candidates.add(new Candidate(order, location, component));
      }
    }
    boolean several = candidates.stream()
        .filter(candidate -> CallFields.CONTRACT.contains(candidate.component().getIdentifier().getNamespace()))
        .count() > 1;
    return candidates.stream().min(Comparator.comparing(Candidate::order, Wrapped::compare))
        .map(candidate -> target(candidate, several)).orElse(CallFields.Target.NONE);
  }

  private record Candidate(List<Integer> order, ComponentLocation location, TypedComponentIdentifier component) {
  }

  private static CallFields.Target target(Candidate candidate, boolean several) {
    String namespace = candidate.component().getIdentifier().getNamespace();
    String name = candidate.component().getIdentifier().getName();
    boolean publish = CallFields.isMessaging(namespace) && "publish".equals(name);
    ComponentLocation location = candidate.location();
    return new CallFields.Target(namespace, name, new TracePointFields.Place(location.getFileName().orElse(null),
        location.getLineInFile().orElse(null), location.getLocation()), publish, AttributesRule.HTTP_ONLY, several);
  }

  /** The numbers of a path under the scope; null for something an error handler runs. */
  private static List<Integer> order(String rest) {
    List<Integer> order = new ArrayList<>();
    for (String part : rest.split("/")) {
      if (part.equals("errorHandler")) {
        return null;
      }
      if (!part.isEmpty() && part.chars().allMatch(c -> c >= '0' && c <= '9')) {
        order.add(Integer.valueOf(part));
      }
    }
    return order;
  }

  private static int compare(List<Integer> left, List<Integer> right) {
    for (int i = 0; i < Math.min(left.size(), right.size()); i++) {
      int difference = Integer.compare(left.get(i), right.get(i));
      if (difference != 0) {
        return difference;
      }
    }
    return Integer.compare(left.size(), right.size());
  }
}
