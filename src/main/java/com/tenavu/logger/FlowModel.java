/*
 * Which flows can log their own start, and which route with APIkit (design.md, "Hand-written
 * start"). Why: it only chooses how early the automatic start is written; the cancellation itself
 * happens at run time. It follows flow-ref and referenced error handlers. What cannot be read, an
 * expression as tracePoint and a dynamic flow-ref count as able to log a start. The parameters of
 * a component come from an internal annotation key, read here only (defaults included). Whether a
 * call's sending parameter is written, for the debug session, is read from the component's own XML
 * (written()), which holds no default. What can go wrong: nothing is
 * thrown; a configuration that cannot be read holds every start to the end.
 */
package com.tenavu.logger;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.xml.namespace.QName;

import org.mule.runtime.api.component.Component;
import org.mule.runtime.api.component.ComponentIdentifier;
import org.mule.runtime.api.component.location.ComponentLocation;
import org.mule.runtime.api.component.location.ConfigurationComponentLocator;
import org.mule.runtime.api.component.location.Location;

/** The references between the containers of the configuration. */
final class FlowModel {

  /**
   * One component that says something here: the global element that holds it, its identifier,
   * its parameters and, for what may reference an error handler, its XML; either of the last two
   * is null when it cannot be read.
   */
  record Node(String container, String namespace, String name, Map<?, ?> parameters, String xml) {
  }

  /** The identifier of a component's parameters, as the runtime annotates them (internal). */
  private static final QName PARAMETERS = new QName("config", "componentParameters");
  /** The ref of an error handler. Attribute by attribute: a value may hold a "greater than". */
  private static final Pattern HANDLER_REFERENCE = Pattern.compile("<(?:[\\w.-]+:)?(?:error-handler|on-error)"
      + "(?:\\s+(?!ref\\s*=)[\\w.:-]+\\s*=\\s*(?:\"[^\"]*\"|'[^']*'))*\\s+ref\\s*=\\s*[\"']([^\"']*)[\"']");
  /** The mule elements whose XML may reference an error handler. */
  private static final Set<String> REFERENCING =
      Set.of("flow", "try", "error-handler", "on-error-continue", "on-error-propagate");

  private final Set<String> containers;
  private final Set<String> starting = new HashSet<>();
  private final Set<String> routing = new HashSet<>();
  private final Map<String, Set<String>> references = new HashMap<>();

  /** A configuration that could not be read: every flow can log a start. */
  static final FlowModel UNKNOWN = new FlowModel(Set.of(), List.of(), null);

  private FlowModel(Set<String> containers, List<Node> nodes, String defaultErrorHandler) {
    this.containers = containers;
    List<String> flows = new ArrayList<>();
    for (Node node : nodes) {
      read(node);
      if ("mule".equals(node.namespace()) && "flow".equals(node.name())) {
        flows.add(node.container());
      }
    }
    if (defaultErrorHandler != null) {
      flows.forEach(flow -> reference(flow, defaultErrorHandler));
    }
  }

  static FlowModel of(Set<String> containers, List<Node> nodes, String defaultErrorHandler) {
    return new FlowModel(containers, nodes, defaultErrorHandler);
  }

  /** The parameters of the component at this path, defaults included; empty when they cannot be read. */
  static Map<?, ?> parameters(ConfigurationComponentLocator locator, String path) {
    Object parameters = locator.find(Location.builderFromStringRepresentation(path).build())
        .map(component -> component.getAnnotation(PARAMETERS)).orElse(null);
    return parameters instanceof Map<?, ?> map ? map : Map.of();
  }

  /**
   * What the XML of the component at this path writes, by name and without the defaults the runtime
   * adds: its attributes and the text of its leaf elements (a body or a content is one), by local
   * name. Empty when the source cannot be read. Why not the parameters of the annotation: they hold
   * the defaults, and a body left unwritten would read as the literal payload.
   */
  static Map<String, String> written(ConfigurationComponentLocator locator, String path) {
    try {
      String xml = locator.find(Location.builderFromStringRepresentation(path).build())
          .map(Component::getDslSource).orElse(null);
      return xml == null ? Map.of() : written(xml);
    } catch (RuntimeException | LinkageError e) {
      return Map.of();
    }
  }

  static Map<String, String> written(String xml) {
    try {
      javax.xml.parsers.DocumentBuilderFactory factory = javax.xml.parsers.DocumentBuilderFactory.newInstance();
      factory.setNamespaceAware(false);
      factory.setFeature(javax.xml.XMLConstants.FEATURE_SECURE_PROCESSING, true);
      factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
      factory.setXIncludeAware(false);
      factory.setExpandEntityReferences(false);
      javax.xml.parsers.DocumentBuilder builder = factory.newDocumentBuilder();
      // Fails closed and silently: the default handler prints "[Fatal Error]" to stderr.
      builder.setErrorHandler(new org.xml.sax.ErrorHandler() {
        @Override
        public void warning(org.xml.sax.SAXParseException e) {
          // Nothing to say.
        }

        @Override
        public void error(org.xml.sax.SAXParseException e) {
          // Nothing to say.
        }

        @Override
        public void fatalError(org.xml.sax.SAXParseException e) throws org.xml.sax.SAXException {
          throw e;
        }
      });
      org.w3c.dom.Element root = builder.parse(new org.xml.sax.InputSource(new java.io.StringReader(xml)))
          .getDocumentElement();
      Map<String, String> written = new HashMap<>();
      collect(root, written, true);
      return written;
    } catch (java.io.IOException | javax.xml.parsers.ParserConfigurationException | org.xml.sax.SAXException
        | RuntimeException e) {
      return Map.of();
    }
  }

  private static void collect(org.w3c.dom.Element element, Map<String, String> written, boolean root) {
    if (root) {
      org.w3c.dom.NamedNodeMap attributes = element.getAttributes();
      for (int i = 0; i < attributes.getLength(); i++) {
        written.put(local(attributes.item(i).getNodeName()), attributes.item(i).getNodeValue());
      }
    }
    boolean leaf = true;
    for (org.w3c.dom.Node child = element.getFirstChild(); child != null; child = child.getNextSibling()) {
      if (child instanceof org.w3c.dom.Element nested) {
        leaf = false;
        collect(nested, written, false);
      }
    }
    if (leaf && !root) {
      written.put(local(element.getNodeName()), element.getTextContent());
    }
  }

  private static String local(String name) {
    return name.substring(name.indexOf(':') + 1);
  }

  /** The model of the deployed configuration. */
  static FlowModel read(ConfigurationComponentLocator locator, String defaultErrorHandler) {
    Set<String> containers = new HashSet<>();
    List<Node> nodes = new ArrayList<>();
    for (ComponentLocation location : locator.findAllLocations()) {
      String path = location.getLocation();
      int slash = path.indexOf('/');
      // The first segment: the root container of a sub-flow names one of its callers.
      String container = slash < 0 ? path : path.substring(0, slash);
      containers.add(container);
      ComponentIdentifier identifier = location.getComponentIdentifier().getIdentifier();
      String namespace = identifier.getNamespace();
      String name = identifier.getName();
      boolean referencing = "mule".equals(namespace) && REFERENCING.contains(name);
      if (referencing || isLog(namespace, name) || isFlowRef(namespace, name) || isRouter(namespace, name)) {
        Component component = locator.find(Location.builderFromStringRepresentation(path).build()).orElse(null);
        Object parameters = component == null ? null : component.getAnnotation(PARAMETERS);
        nodes.add(new Node(container, namespace, name, parameters instanceof Map<?, ?> map ? map : null,
            referencing && component != null ? component.getDslSource() : null));
      }
    }
    return of(containers, nodes, defaultErrorHandler);
  }

  boolean canLogStart(String flow) {
    return this == UNKNOWN || reaches(flow, starting::contains);
  }

  /** Whether an APIkit router can run in the flow or in what it references. */
  boolean routes(String flow) {
    return reaches(flow, routing::contains);
  }

  /** Whether {@code found} holds for the flow or for anything it references, however deep. */
  private boolean reaches(String flow, Predicate<String> found) {
    Deque<String> todo = new ArrayDeque<>(List.of(flow));
    Set<String> seen = new HashSet<>();
    while (!todo.isEmpty()) {
      String container = todo.pop();
      if (seen.add(container)) {
        if (found.test(container)) {
          return true;
        }
        todo.addAll(references.getOrDefault(container, Set.of()));
      }
    }
    return false;
  }

  private void read(Node node) {
    Map<?, ?> parameters = node.parameters();
    if (isRouter(node.namespace(), node.name())) {
      routing.add(node.container());
    } else if (isLog(node.namespace(), node.name())) {
      if (parameters == null) {
        starting.add(node.container());
      } else if (parameters.get("tracePoint") != null) {
        String point = String.valueOf(parameters.get("tracePoint"));
        if (TracePoints.startsFlow(point) || point.contains("#[") || point.contains("${")) {
          starting.add(node.container());
        }
      }
    } else if (isFlowRef(node.namespace(), node.name())) {
      Object target = parameters == null ? null : parameters.get("name");
      if (target == null || String.valueOf(target).contains("#[")) {
        starting.add(node.container());
      } else {
        reference(node.container(), String.valueOf(target));
      }
    } else if (node.xml() == null) {
      starting.add(node.container());
    } else {
      Matcher matcher = HANDLER_REFERENCE.matcher(node.xml());
      while (matcher.find()) {
        reference(node.container(), matcher.group(1));
      }
    }
  }

  private void reference(String from, String to) {
    references.computeIfAbsent(from, key -> new HashSet<>()).add(to);
    if (!containers.contains(to)) {
      // Not listed: it cannot be read, so whoever references it can log a start.
      starting.add(from);
    }
  }

  private static boolean isLog(String namespace, String name) {
    return "tenavu-logger".equals(namespace) && ("log".equals(name) || "log-to-target".equals(name));
  }

  private static boolean isFlowRef(String namespace, String name) {
    return "mule".equals(namespace) && "flow-ref".equals(name);
  }

  static boolean isRouter(String namespace, String name) {
    return "apikit".equals(namespace) && "router".equals(name);
  }
}
