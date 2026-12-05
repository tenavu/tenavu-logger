/*
 * Extension models as the runtime's ExtensionManager gives them, built from proxies: an
 * extension with its prefix, operations at its level or under a configuration, and each
 * operation's declared output attributes type.
 */
package com.tenavu.logger;

import java.util.List;
import java.util.Map;
import java.util.Set;

import org.mule.metadata.api.model.MetadataType;
import org.mule.metadata.api.model.ObjectType;
import org.mule.metadata.api.model.VoidType;
import org.mule.runtime.api.meta.model.ExtensionModel;
import org.mule.runtime.api.meta.model.OutputModel;
import org.mule.runtime.api.meta.model.XmlDslModel;
import org.mule.runtime.api.meta.model.config.ConfigurationModel;
import org.mule.runtime.api.meta.model.operation.OperationModel;

final class Models {

  private Models() {
  }

  static MetadataType none() {
    return Fakes.proxy(VoidType.class, Map.of());
  }

  /** An object type with a ClassInformationAnnotation of that class name. */
  static MetadataType of(String className) {
    return Fakes.proxy(ObjectType.class,
        Map.of("getAnnotations", Set.of(new Fakes.ClassInformationAnnotation(className))));
  }

  /** An object type whose ClassInformationAnnotation cannot be read. */
  static MetadataType unreadable() {
    return Fakes.proxy(ObjectType.class,
        Map.of("getAnnotations", Set.of(new Fakes.Unreadable.ClassInformationAnnotation())));
  }

  /** An object type with no class: what a custom static type gives. */
  static MetadataType noClass() {
    return Fakes.proxy(ObjectType.class, Map.of());
  }

  static OperationModel operation(String name, MetadataType attributes) {
    OutputModel output = Fakes.proxy(OutputModel.class, attributes == null ? Map.of() : Map.of("getType", attributes));
    return Fakes.proxy(OperationModel.class, Map.of("getName", name, "getOutputAttributes", output));
  }

  static ExtensionModel extension(String prefix, List<OperationModel> operations,
      List<OperationModel> underConfiguration) {
    ConfigurationModel configuration = Fakes.proxy(ConfigurationModel.class,
        Map.of("getOperationModels", underConfiguration));
    return Fakes.proxy(ExtensionModel.class, Map.of("getXmlDslModel", XmlDslModel.builder().setPrefix(prefix).build(),
        "getOperationModels", operations, "getConfigurationModels", List.of(configuration)));
  }
}
