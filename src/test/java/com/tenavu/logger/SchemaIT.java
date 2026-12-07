/*
 * The public names, read from the XML schema of the built extension. Why: they are what
 * applications write, and a published name cannot be taken back. The schema is derived from
 * the extension model of the build, as the runtime derives it.
 */
package com.tenavu.logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.io.IOException;
import java.io.StringReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mule.metadata.api.annotation.TypeIdAnnotation;
import org.mule.runtime.api.dsl.DslResolvingContext;
import org.mule.runtime.api.meta.ExpressionSupport;
import org.mule.runtime.api.meta.model.ExtensionModel;
import org.mule.runtime.api.meta.model.display.LayoutModel;
import org.mule.runtime.api.meta.model.operation.OperationModel;
import org.mule.runtime.api.meta.model.parameter.ParameterModel;
import org.mule.runtime.extension.api.persistence.ExtensionModelJsonSerializer;
import org.mule.runtime.module.extension.internal.capability.xml.schema.DefaultExtensionSchemaGenerator;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;

class SchemaIT {

  private static final String NAMESPACE = "http://tenavu.com/schema/mule/tenavu-logger";
  private static final List<String> PARAMETERS = List.of("level", "message", "eventName", "tracePoint",
      "processStage", "outcome", "outcomeCategory", "loggerCategory", "businessKey", "content", "payload", "attributes",
      "messageAttributes", "error", "status", "problem", "failedStatuses");

  @Test
  @DisplayName("Names in the schema")
  void namesInTheSchema() throws Exception {
    Document schema = schema();
    Element root = schema.getDocumentElement();
    assertEquals(NAMESPACE, root.getAttribute("targetNamespace"));
    assertEquals("Tenavu Logger", model().getName());
    assertEquals("tenavu-logger", model().getXmlDslModel().getPrefix());

    // The elements an application can write: the two operations, the scope and "config", the
    // global element, which takes its name and the seven settings of connector-config.
    Map<String, String> topLevel = new LinkedHashMap<>();
    List<String> others = new ArrayList<>();
    for (Element element : children(root, "element")) {
      if (element.getAttribute("substitutionGroup").endsWith(":abstract-operator")) {
        topLevel.put(element.getAttribute("name"), localName(element.getAttribute("type")));
      } else {
        others.add(element.getAttribute("name"));
        assertEquals(Set.of("name", "environmentName", "serviceVersion", "apiLayer", "payloadEnabled",
            "summaryEnabled", "businessKeyAdopt", "logHeaders"), parameters(element).keySet());
        assertEquals(List.of(), parameters(element).entrySet().stream().filter(Map.Entry::getValue)
            .map(Map.Entry::getKey).filter(name -> !name.equals("name")).toList());
      }
    }
    assertEquals(Set.of("log", "log-json", "log-request"), topLevel.keySet(), topLevel.toString());
    assertEquals(List.of("config"), others);

    String scope = topLevel.remove("log-request");
    Map<String, Boolean> scopeParameters = parameters(complexType(root, scope));
    assertEquals(Set.of("loggerCategory", "level", "message", "eventName", "processStage", "peer", "payload",
        "messageAttributes", "attributes", "target", "targetValue"), scopeParameters.keySet());
    assertEquals(List.of(), scopeParameters.entrySet().stream().filter(Map.Entry::getValue).toList());

    for (Map.Entry<String, String> operation : topLevel.entrySet()) {
      Element type = complexType(root, operation.getValue());
      Map<String, Boolean> parameters = parameters(type);
      List<String> expected = new ArrayList<>(PARAMETERS);
      if (operation.getKey().equals("log-json")) {
        expected.add("target");
        expected.add("targetValue");
      }
      assertEquals(Set.copyOf(expected), parameters.keySet(), operation.getKey());
      assertEquals(List.of("message"),
          parameters.entrySet().stream().filter(Map.Entry::getValue).map(Map.Entry::getKey).toList(),
          operation.getKey());
      // A literal or an expression: outcomeCategory text, businessKey of any type.
      assertEquals("xs:string", attributeType(type, "businessKey"), operation.getKey());
      assertEquals("mule:expressionString", attributeType(type, "outcomeCategory"), operation.getKey());
    }

    assertEquals("xs:string", attributeType(complexType(root, scope), "loggerCategory"));
    for (Map.Entry<String, String> operation : topLevel.entrySet()) {
      assertEquals("xs:string", attributeType(complexType(root, operation.getValue()), "loggerCategory"),
          operation.getKey());
    }

    int categories = 0;
    for (OperationModel operation : model().getOperationModels()) {
      for (ParameterModel parameter : operation.getAllParameterModels()) {
        if (parameter.getName().equals("loggerCategory")) {
          // Every other parameter takes an expression; the logger name is configuration only.
          assertEquals(ExpressionSupport.NOT_SUPPORTED, parameter.getExpressionSupport(), operation.getName());
          categories++;
        }
        if (parameter.getName().equals("businessKey")) {
          assertEquals(Object.class.getName(),
              parameter.getType().getAnnotation(TypeIdAnnotation.class).orElseThrow().getValue());
          // A literal is the key itself, not the name of a global element.
          assertFalse(parameter.getDslConfiguration().allowsReferences());
        }
      }
    }
    assertEquals(3, categories);
    // The DataWeave functions, TenavuLogger::businessHeaders(value) and businessProperties(value).
    Map<String, List<String>> functions = new LinkedHashMap<>();
    model().getFunctionModels().forEach(function -> functions.put(function.getName(),
        function.getAllParameterModels().stream().map(ParameterModel::getName).toList()));
    assertEquals(Map.of("businessHeaders", List.of("value"), "businessProperties", List.of("value")), functions);
  }

  @Test
  @DisplayName("Help and lists: every parameter has a summary, the free ones an example, the fixed ones a list")
  void helpAndLists() throws Exception {
    Map<String, String> lists = Map.of("level", "LevelValues", "tracePoint", "TracePointValues",
        "outcomeCategory", "OutcomeCategoryValues", "apiLayer", "ApiLayerValues", "payloadEnabled", "BooleanValues",
        "summaryEnabled", "BooleanValues", "businessKeyAdopt", "BooleanValues");
    // What Mule adds to every element: the model has no text of ours for them.
    Set<String> byMule = Set.of("target", "targetValue", "name", "expirationPolicy", "errorMappings");
    // The parameters that take their value from the message need no example: the default is the example.
    Set<String> noExample = Set.of("payload", "messageAttributes", "error", "status", "failedStatuses");
    List<String> without = new ArrayList<>();
    List<String> seen = new ArrayList<>();
    List<ParameterModel> all = new ArrayList<>();
    model().getOperationModels().forEach(operation -> all.addAll(operation.getAllParameterModels()));
    model().getConfigurationModels().forEach(config -> all.addAll(config.getAllParameterModels()));
    for (ParameterModel parameter : all) {
      String name = parameter.getName();
      if (byMule.contains(name)) {
        continue;
      }
      // The summary: the Javadoc is not read into the model by this build, so the help is @Summary.
      String summary = parameter.getDisplayModel().map(display -> display.getSummary()).orElse("");
      if (summary == null || summary.isBlank()) {
        without.add(name + ": summary");
      }
      String example = parameter.getDisplayModel().map(display -> display.getExample()).orElse("");
      if ((example == null || example.isBlank()) && !noExample.contains(name)) {
        without.add(name + ": example");
      }
      if (name.equals("processStage") || name.equals("outcome")) {
        assertEquals(true, example.matches("[a-z0-9]+(_[a-z0-9]+)*"), name + ": " + example);
      }
      if (lists.containsKey(name)) {
        seen.add(name);
        // An open list: the editor offers the values and takes another text, or an expression.
        var provider = parameter.getValueProviderModel().orElseThrow(() -> new AssertionError(name + " has no list"));
        assertEquals(true, provider.isOpen(), name);
        assertEquals("com.tenavu.logger.internal." + lists.get(name), provider.getProviderId(), name);
      }
    }
    assertEquals(List.of(), without);
    // No expression in the element, so its configuration is the same for every event.
    model().getConfigurationModels().forEach(config -> config.getAllParameterModels().stream()
        .filter(parameter -> !byMule.contains(parameter.getName()))
        .forEach(parameter -> assertEquals("NOT_SUPPORTED", parameter.getExpressionSupport().name(), parameter.getName())));
    assertEquals(true, seen.containsAll(lists.keySet()), seen.toString());
  }

  private static String attributeType(Element type, String name) {
    NodeList attributes = type.getElementsByTagNameNS(XMLConstants.W3C_XML_SCHEMA_NS_URI, "attribute");
    for (int i = 0; i < attributes.getLength(); i++) {
      Element attribute = (Element) attributes.item(i);
      if (attribute.getAttribute("name").equals(name)) {
        return attribute.getAttribute("type");
      }
    }
    throw new AssertionError("no attribute " + name);
  }

  @Test
  @DisplayName("Visible parameters: the context parameters default to the message and sit in the Advanced tab")
  void visibleParameters() throws Exception {
    Map<String, String> defaults = Map.of("payload", "#[payload]", "messageAttributes", "#[attributes]",
        "error", "#[error]", "status", "#[vars.httpStatus]", "failedStatuses", "#[vars.tenavuFailedStatuses]");
    List<String> seen = new ArrayList<>();
    for (OperationModel operation : model().getOperationModels()) {
      for (ParameterModel parameter : operation.getAllParameterModels()) {
        if (defaults.containsKey(parameter.getName()) && !(operation.getName().equals("logRequest")
            && !Set.of("payload", "messageAttributes").contains(parameter.getName()))) {
          seen.add(operation.getName() + "." + parameter.getName());
          assertEquals(defaults.get(parameter.getName()), parameter.getDefaultValue(), operation.getName());
          assertEquals("Advanced", parameter.getLayoutModel().flatMap(LayoutModel::getTabName).orElse(null),
              operation.getName() + "." + parameter.getName());
          assertFalse(parameter.isRequired());
        }
      }
    }
    assertEquals(12, seen.size(), seen.toString());
  }

  private static ExtensionModel model() throws IOException {
    Path json = Path.of(System.getProperty("tenavu.build.directory"), "temporal-extension-model.json");
    return new ExtensionModelJsonSerializer().deserialize(Files.readString(json));
  }

  private static Document schema() throws Exception {
    ExtensionModel model = model();
    String xsd = new DefaultExtensionSchemaGenerator().generate(model,
        DslResolvingContext.getDefault(Set.of(model)));
    Files.writeString(Path.of(System.getProperty("tenavu.build.directory"), "mule-tenavu-logger.xsd"), xsd);
    DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
    factory.setNamespaceAware(true);
    return factory.newDocumentBuilder().parse(new InputSource(new StringReader(xsd)));
  }

  /**
   * The parameters of an operation's type with whether each is required: its attributes, and
   * the child elements a parameter may be written as. Mule's own children are left out.
   */
  private static Map<String, Boolean> parameters(Element type) {
    Map<String, Boolean> parameters = new LinkedHashMap<>();
    NodeList attributes = type.getElementsByTagNameNS(XMLConstants.W3C_XML_SCHEMA_NS_URI, "attribute");
    for (int i = 0; i < attributes.getLength(); i++) {
      Element attribute = (Element) attributes.item(i);
      // Not those nested inside a child element, such as the key and value of a map entry.
      if (!attribute.getParentNode().getLocalName().equals("extension")) {
        continue;
      }
      parameters.put(attribute.getAttribute("name"), attribute.getAttribute("use").equals("required"));
    }
    NodeList elements = type.getElementsByTagNameNS(XMLConstants.W3C_XML_SCHEMA_NS_URI, "element");
    for (int i = 0; i < elements.getLength(); i++) {
      Element element = (Element) elements.item(i);
      String name = element.getAttribute("name");
      if (name.isEmpty() || !element.getParentNode().getParentNode().getParentNode().getLocalName().equals("extension")) {
        continue;
      }
      String camel = camelCase(name);
      parameters.putIfAbsent(camel, !element.getAttribute("minOccurs").equals("0"));
    }
    return parameters;
  }

  private static String camelCase(String name) {
    StringBuilder out = new StringBuilder();
    boolean upper = false;
    for (char c : name.toCharArray()) {
      if (c == '-') {
        upper = true;
      } else {
        out.append(upper ? Character.toUpperCase(c) : c);
        upper = false;
      }
    }
    return out.toString();
  }

  private static List<Element> children(Element parent, String localName) {
    List<Element> children = new ArrayList<>();
    for (var node = parent.getFirstChild(); node != null; node = node.getNextSibling()) {
      if (node instanceof Element element && localName.equals(element.getLocalName())) {
        children.add(element);
      }
    }
    return children;
  }

  private static Element complexType(Element root, String name) {
    return children(root, "complexType").stream()
        .filter(type -> type.getAttribute("name").equals(name))
        .findFirst()
        .orElseThrow(() -> new AssertionError("no type " + name));
  }

  private static String localName(String qualified) {
    assertFalse(qualified.isEmpty());
    return qualified.substring(qualified.indexOf(':') + 1);
  }
}
