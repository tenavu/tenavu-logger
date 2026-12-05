/*
 * The attributes rule read from the extension model: one test per kind of declared type, where
 * the operation is listed, and each way the lookup can fail. Named after the scenarios of the
 * outbound-request-logging spec ("Attributes of the call").
 */
package com.tenavu.logger;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mule.runtime.api.meta.model.ExtensionModel;

class AttributesRuleTest {

  private static final String FILE_ATTRIBUTES = "org.mule.extension.file.common.api.FileAttributes";

  private final List<ExtensionModel> runtime = List.of(
      Models.extension("http", List.of(), List.of(Models.operation("request",
          Models.of("org.mule.extension.http.api.HttpResponseAttributes")))),
      Models.extension("file", List.of(Models.operation("write", Models.none())),
          List.of(Models.operation("read", Models.of(FILE_ATTRIBUTES)))),
      Models.extension("db", List.of(Models.operation("bulkInsert", Models.none())), List.of()),
      Models.extension("jms", List.of(), List.of(Models.operation("consume", Models.of("java.lang.Object")),
          Models.operation("publishConsume", Models.noClass()))));

  @Test
  @DisplayName("A void type: never read")
  void voidType() {
    assertEquals(AttributesRule.NEVER, AttributesRule.of(runtime, "file", "write"));
  }

  @Test
  @DisplayName("A class, for an operation under a configuration")
  void declaredClass() {
    assertEquals(new AttributesRule(AttributesRule.Kind.CLASS, FILE_ATTRIBUTES), AttributesRule.of(runtime, "file", "read"));
    assertEquals(AttributesRule.Kind.CLASS, AttributesRule.of(runtime, "http", "request").kind());
  }

  @Test
  @DisplayName("Object or no class: identity")
  void noClass() {
    assertEquals(AttributesRule.IDENTITY, AttributesRule.of(runtime, "jms", "consume"));
    assertEquals(AttributesRule.IDENTITY, AttributesRule.of(runtime, "jms", "publish-consume"));
  }

  @Test
  @DisplayName("The element bulk-insert is the operation bulkInsert")
  void elementName() {
    assertEquals(AttributesRule.NEVER, AttributesRule.of(runtime, "db", "bulk-insert"));
    assertEquals("bulkInsert", AttributesRule.camel("bulk-insert"));
    assertEquals("request", AttributesRule.camel("request"));
  }

  @Test
  @DisplayName("Model not readable: an operation the model does not list, an unknown prefix, a model that throws")
  void modelNotReadable() {
    assertEquals(AttributesRule.HTTP_ONLY, AttributesRule.of(runtime, "file", "copy"));
    assertEquals(AttributesRule.HTTP_ONLY, AttributesRule.of(runtime, "sftp", "read"));
    assertEquals(AttributesRule.HTTP_ONLY, AttributesRule.of(null, "http", "request"));
    ExtensionModel broken = Fakes.proxy(ExtensionModel.class,
        Map.of("getXmlDslModel", new IllegalStateException("internal API changed")));
    assertEquals(AttributesRule.HTTP_ONLY, AttributesRule.of(List.of(broken), "http", "request"));
    ExtensionModel noType = Models.extension("vm", List.of(Models.operation("consume", null)), List.of());
    assertEquals(AttributesRule.HTTP_ONLY, AttributesRule.of(List.of(noType), "vm", "consume"));
    // A class annotation that cannot be read is not "no class".
    assertEquals(AttributesRule.HTTP_ONLY, AttributesRule.of(Models.unreadable()));
    ExtensionModel unreadable = Models.extension("http", List.of(Models.operation("request", Models.unreadable())),
        List.of());
    assertEquals(AttributesRule.HTTP_ONLY, AttributesRule.of(List.of(unreadable), "http", "request"));
  }
}
