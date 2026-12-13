/*
 * The global element of the extension, tenavu-logger:config. Why: a Mule developer looks in the
 * global configuration for what an application must set, with the property that fills it as the
 * example. Every field is optional and takes the value of the property of the same meaning, so an
 * application with the properties only works as before. How to use: name the properties the
 * deployment sets, for example environmentName="${tenavu.environment.name}"; a field takes a text or
 * a property, never an expression, so the configuration is the same for every event. What can go
 * wrong: a field and its property that give different values are warned about once, naming the
 * field, and nothing is written. The key of the hash is not a field: it stays a secure property.
 */
package com.tenavu.logger.internal;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import org.mule.runtime.api.meta.ExpressionSupport;
import org.mule.runtime.extension.api.annotation.Expression;
import org.mule.runtime.extension.api.annotation.param.Optional;
import org.mule.runtime.extension.api.annotation.param.Parameter;
import org.mule.runtime.extension.api.annotation.param.display.Example;
import org.mule.runtime.extension.api.annotation.param.display.Summary;
import org.mule.runtime.extension.api.annotation.values.OfValues;

/** The settings of the application's events. */
public class TenavuLoggerConfig {

  private static final Map<String, String> PROPERTIES = new LinkedHashMap<>();

  static {
    PROPERTIES.put("environmentName", "tenavu.environment.name");
    PROPERTIES.put("serviceVersion", "tenavu.service.version");
    PROPERTIES.put("apiLayer", "tenavu.api.layer");
    PROPERTIES.put("payloadEnabled", "tenavu.payload.enabled");
    PROPERTIES.put("summaryEnabled", "tenavu.summary.enabled");
    PROPERTIES.put("businessKeyAdopt", "tenavu.business_key.adopt");
    PROPERTIES.put("logHeaders", "tenavu.log.headers");
  }

  /** deployment.environment.name of every event; the property each environment sets. Required: here or as the property. */
  @Parameter
  @Optional
  @Expression(ExpressionSupport.NOT_SUPPORTED)
  @Summary("The environment of every event (deployment.environment.name). Give the property each environment sets, as in the example. Required: here or as the property.")
  @Example("${tenavu.environment.name}")
  String environmentName;

  /** service.version of every event; absent when neither this nor the property gives one. */
  @Parameter
  @Optional
  @Expression(ExpressionSupport.NOT_SUPPORTED)
  @Summary("The version of the service (service.version) of every event; left out when neither this nor the property gives one.")
  @Example("${tenavu.service.version}")
  String serviceVersion;

  /** The API-led layer of the application: experience, process or system (contract section 1, "API layer"). */
  @Parameter
  @Optional
  @Expression(ExpressionSupport.NOT_SUPPORTED)
  @Summary("The API-led layer of the application: experience, process or system.")
  @OfValues(ApiLayerValues.class)
  @Example("process")
  String apiLayer;

  /** Whether the message payload may be written at DEBUG on the flows' ends; false when not set. */
  @Parameter
  @Optional
  @Expression(ExpressionSupport.NOT_SUPPORTED)
  @Summary("Whether the message payload may be written at DEBUG on the flows' ends. false when not set.")
  @OfValues(BooleanValues.class)
  @Example("false")
  String payloadEnabled;

  /** Whether the ends of a flow carry the execution summary; true when not set. */
  @Parameter
  @Optional
  @Expression(ExpressionSupport.NOT_SUPPORTED)
  @Summary("Whether the ends of a flow carry the execution summary. true when not set.")
  @OfValues(BooleanValues.class)
  @Example("true")
  String summaryEnabled;

  /** Whether a received business key is adopted; true, and false on the experience layer, when not set. */
  @Parameter
  @Optional
  @Expression(ExpressionSupport.NOT_SUPPORTED)
  @Summary("Whether a business key received from a caller is adopted. true when not set, false on the experience layer.")
  @OfValues(BooleanValues.class)
  @Example("true")
  String businessKeyAdopt;

  /** The headers an event at DEBUG carries, separated by commas. */
  @Parameter
  @Optional
  @Expression(ExpressionSupport.NOT_SUPPORTED)
  @Summary("The headers an event at DEBUG carries, separated by commas.")
  @Example("content-type,accept,x-correlation-id")
  String logHeaders;

  /** The values this element gives, by the name of the property of the same meaning; none for a field left out. */
  public Map<String, String> values() {
    Map<String, String> given = new LinkedHashMap<>();
    put(given, "environmentName", environmentName);
    put(given, "serviceVersion", serviceVersion);
    put(given, "apiLayer", apiLayer);
    put(given, "payloadEnabled", payloadEnabled);
    put(given, "summaryEnabled", summaryEnabled);
    put(given, "businessKeyAdopt", businessKeyAdopt);
    put(given, "logHeaders", logHeaders);
    return given;
  }

  /** The name of the field that fills this property. */
  public static String field(String property) {
    return PROPERTIES.entrySet().stream().filter(entry -> entry.getValue().equals(property))
        .map(Map.Entry::getKey).findFirst().orElse(property);
  }

  /** The names of the fields, in the order of the element. */
  public static Set<String> fields() {
    return PROPERTIES.keySet();
  }

  private void put(Map<String, String> given, String field, String value) {
    if (value != null && !value.isEmpty()) {
      given.put(PROPERTIES.get(field), value);
    }
  }
}
