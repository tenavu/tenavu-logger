/*
 * Whether the attributes after a call are the call's own (design.md, "The declared attributes
 * type"). Why: file:write, sftp:write and jms:publish leave the previous call's attributes on the
 * message and the db operations set them to null (measured on CE 4.9.0), so what the message
 * holds after a call says nothing by itself; the operation's declared output attributes type
 * does. What can go wrong: the extension model is internal API (ADR 9); any failure to read it
 * gives HTTP_ONLY, the behaviour before this rule.
 */
package com.tenavu.logger;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

import org.mule.metadata.api.model.MetadataType;
import org.mule.metadata.api.model.VoidType;
import org.mule.runtime.api.meta.model.ExtensionModel;
import org.mule.runtime.api.meta.model.config.ConfigurationModel;
import org.mule.runtime.api.meta.model.operation.OperationModel;

/** How the attributes after a call are read: never, by class name, by identity, or only for http. */
record AttributesRule(Kind kind, String className) {

  /** The four rules. */
  enum Kind {
    /** The operation declares no attributes: whatever the message holds is an earlier call's. */
    NEVER,
    /** The attributes are the call's own when their class, a superclass or an interface has the declared name. */
    CLASS,
    /** No class is declared: the attributes are the call's own when they are another object than before. */
    IDENTITY,
    /** The model could not be read: only http's attributes are read, as before this rule. */
    HTTP_ONLY
  }

  static final AttributesRule NEVER = new AttributesRule(Kind.NEVER, null);
  static final AttributesRule IDENTITY = new AttributesRule(Kind.IDENTITY, null);
  static final AttributesRule HTTP_ONLY = new AttributesRule(Kind.HTTP_ONLY, null);

  /** jms:consume declares java.lang.Object (CE 4.9.0): a name every class has, so no class at all. */
  private static final String OBJECT = Object.class.getName();
  private static final String CLASS_INFORMATION = "ClassInformationAnnotation";

  /**
   * The rule of the operation whose XML element is {@code element} in the extension whose prefix
   * is {@code prefix}; HTTP_ONLY when the model cannot be read or does not list it.
   */
  static AttributesRule of(Iterable<ExtensionModel> extensions, String prefix, String element) {
    if (extensions == null || prefix == null || element == null) {
      return HTTP_ONLY;
    }
    try {
      for (ExtensionModel extension : extensions) {
        if (prefix.equals(extension.getXmlDslModel().getPrefix())) {
          OperationModel operation = operation(extension, element);
          return operation == null ? HTTP_ONLY : of(operation.getOutputAttributes().getType());
        }
      }
    } catch (RuntimeException | LinkageError e) {
      // Internal API (ADR 9): any failure leaves the behaviour before this rule.
    }
    return HTTP_ONLY;
  }

  /** The rule of a declared type: void, a class other than Object, or anything else. */
  static AttributesRule of(MetadataType type) {
    if (type == null) {
      return HTTP_ONLY;
    }
    if (type instanceof VoidType) {
      return NEVER;
    }
    String name;
    try {
      name = className(type);
    } catch (RuntimeException e) {
      // An annotation that names a class nobody can read: not "no class", so as before this rule.
      return HTTP_ONLY;
    }
    return name == null || name.isEmpty() || name.equals(OBJECT) ? IDENTITY : new AttributesRule(Kind.CLASS, name);
  }

  /** At the extension's level or under one of its configurations; the element's name or its camel case. */
  private static OperationModel operation(ExtensionModel extension, String element) {
    List<OperationModel> all = new ArrayList<>(extension.getOperationModels());
    for (ConfigurationModel configuration : extension.getConfigurationModels()) {
      all.addAll(configuration.getOperationModels());
    }
    String camel = camel(element);
    for (OperationModel operation : all) {
      if (element.equals(operation.getName()) || camel.equals(operation.getName())) {
        return operation;
      }
    }
    return null;
  }

  /** bulk-insert is the element of the operation bulkInsert. */
  static String camel(String element) {
    StringBuilder out = new StringBuilder(element.length());
    boolean upper = false;
    for (int i = 0; i < element.length(); i++) {
      char c = element.charAt(i);
      if (c == '-') {
        upper = true;
      } else {
        out.append(upper ? Character.toUpperCase(c) : c);
        upper = false;
      }
    }
    return out.toString();
  }

  /**
   * The class name of a ClassInformationAnnotation, read by name: the annotation's class lives in
   * the runtime's metadata module, which this extension does not compile against. Null when there
   * is no such annotation; IllegalStateException when there is one that cannot be read.
   */
  private static String className(MetadataType type) {
    for (Object annotation : type.getAnnotations()) {
      if (annotation != null && annotation.getClass().getSimpleName().equals(CLASS_INFORMATION)) {
        Object name;
        try {
          Method getter = annotation.getClass().getMethod("getClassname");
          name = getter.invoke(annotation);
        } catch (ReflectiveOperationException | RuntimeException e) {
          throw new IllegalStateException("unreadable " + CLASS_INFORMATION, e);
        }
        if (name instanceof String text) {
          return text;
        }
        throw new IllegalStateException(CLASS_INFORMATION + " without a class name");
      }
    }
    return null;
  }
}
