/*
 * What the log-request scope fills by itself around an outbound call (contract section 1, the
 * rows of client.start, client.end and producer.send). Why: plain Java over what the scope
 * already holds, so every row is tested without a runtime. Light by rule: the result's
 * attributes are read only for the HTTP connector, because after another connector's call they
 * may still be those of an earlier HTTP call (measured on CE 4.9.0), and the DEBUG extras only
 * for an event written at DEBUG or TRACE. What can go wrong: nothing is thrown; what cannot be
 * read is left out.
 */
package com.tenavu.logger;

import com.tenavu.logger.policy.DataPolicy;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
import java.util.Set;

import org.mule.runtime.extension.api.runtime.operation.Result;

/** Derives the fields of the scope's events. */
final class CallFields {

  /** The operation a scope wraps: its prefix, where it is written and whether it is a publish. */
  record Target(String connector, TracePointFields.Place place, boolean publish) {
    static final Target NONE = new Target(null, null, false);
  }

  /** Whether {@code namespace} is a messaging connector whose publish is a producer.send. */
  static boolean isMessaging(String namespace) {
    return MESSAGING.contains(namespace);
  }

  private static final Set<String> MESSAGING = Set.of("jms", "anypoint-mq", "amqp", "vm", "kafka", "ibm-mq");
  /** The keys the scope owns on every one of its events, whatever the event holds. */
  private static final Set<String> KEYS = Set.of("server.service.name", "code.file.path", "code.line.number",
      "messaging.system.name", "http.request.body.size", "http.response.status_code", "http.response.body.size");
  private static final String RESPONSE_HEADER_PREFIX = "http.response.header.";
  private static final String HTTP = "http";

  private final ContextReader reader;

  CallFields(ContextReader reader) {
    this.reader = reader;
  }

  /** client.start. */
  TracePointFields.Derived start(Target target, String peer, TracePointFields.Held payload) {
    Map<String, Object> fields = common(target, peer);
    put(fields, "tenavu.media_type", TracePointFields.mediaType(payload.mediaType()));
    if (HTTP.equals(target.connector())) {
      payload.byteLength().ifPresent(size -> fields.put("http.request.body.size", size));
    }
    return derived(fields);
  }

  /** The end of a call that succeeded: client.end, or producer.send for a publish. */
  TracePointFields.Derived end(Target target, String peer, Result<?, ?> result, Severity severity,
      List<String> headers, Warnings warnings) {
    Map<String, Object> fields = common(target, peer);
    if (HTTP.equals(target.connector()) && result != null) {
      response(result, severity, headers, fields, warnings);
    }
    return derived(fields);
  }

  /** The end of a call that failed: what the scope knows without the result. */
  TracePointFields.Derived failed(Target target, String peer) {
    return derived(common(target, peer));
  }

  private void response(Result<?, ?> result, Severity severity, List<String> headers, Map<String, Object> fields,
      Warnings warnings) {
    Object attributes = result.getAttributes().orElse(null);
    Object status = reader.read(attributes, "getStatusCode", "http.response.status_code", warnings);
    if (status instanceof Integer code && code >= 100 && code <= 599) {
      fields.put("http.response.status_code", code);
    }
    Map<?, ?> received = reader.read(attributes, "getHeaders", "http.response.body.size", warnings) instanceof Map<?, ?> map
        ? map : null;
    OptionalLong size = result.getByteLength();
    if (size.isPresent()) {
      fields.put("http.response.body.size", size.getAsLong());
    } else if (received != null) {
      Long length = length(ContextReader.header(received, "content-length"));
      put(fields, "http.response.body.size", length);
    }
    if (severity.isDiagnostic() && received != null) {
      for (String name : headers) {
        // A floor name never goes through, even when the list names it.
        List<String> values = DataPolicy.isFloorName(name) ? List.of() : ContextReader.header(received, name);
        if (!values.isEmpty()) {
          fields.put(RESPONSE_HEADER_PREFIX + name, new ArrayList<>(values));
        }
      }
    }
  }

  private static Map<String, Object> common(Target target, String peer) {
    Map<String, Object> fields = new LinkedHashMap<>();
    put(fields, "tenavu.connector", target.connector());
    put(fields, "server.service.name", peer == null || peer.isEmpty() ? null : peer);
    TracePointFields.Place place = target.place();
    if (place != null) {
      put(fields, "tenavu.component.path", place.path());
      put(fields, "code.file.path", place.file());
      put(fields, "code.line.number", place.line());
    }
    if (target.publish()) {
      fields.put("messaging.system.name", target.connector());
    }
    return fields;
  }

  private static TracePointFields.Derived derived(Map<String, Object> fields) {
    return new TracePointFields.Derived(fields, null, List.of(), KEYS, RESPONSE_HEADER_PREFIX);
  }

  private static Long length(List<String> values) {
    if (values.isEmpty()) {
      return null;
    }
    try {
      long length = Long.parseLong(values.get(0).trim());
      return length >= 0 ? length : null;
    } catch (NumberFormatException e) {
      return null;
    }
  }

  private static void put(Map<String, Object> fields, String key, Object value) {
    if (value != null) {
      fields.put(key, value);
    }
  }
}
