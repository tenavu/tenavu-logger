/*
 * What the log-request scope fills by itself around an outbound call (contract section 1, the
 * rows of client.start, client.end and producer.send, and "Fields per connector"). Why: plain
 * Java over what the scope already holds, so every row is tested without a runtime. Light by
 * rule: the attributes after a call are read only when the wrapped operation's declared type says
 * they are the call's own (AttributesRule), because after file:write, sftp:write or jms:publish
 * they are still an earlier call's (measured on CE 4.9.0); the error is walked once, at most 64
 * causes deep; and the DEBUG extras are read only for an event written at DEBUG or TRACE. Never
 * read: a statement, an exception's message, a fault's reason or detail, JMS user properties, a
 * file's path or name (contract section 1, "What a call's fields NEVER carry"). What can go wrong:
 * nothing is thrown; what cannot be read is left out.
 */
package com.tenavu.logger;

import com.tenavu.logger.internal.policy.DataPolicy;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;

import javax.xml.namespace.QName;

import org.mule.runtime.api.exception.ErrorMessageAwareException;
import org.mule.runtime.api.message.Message;
import org.mule.runtime.extension.api.runtime.operation.Result;

/** Derives the fields of the scope's events. */
final class CallFields {

  /**
   * The operation a scope wraps: its prefix and element name, where it is written, whether it is a
   * publish, how its attributes are read (AttributesRule) and whether the scope wraps more than
   * one operation of the contract's connectors.
   */
  record Target(String connector, String operation, TracePointFields.Place place, boolean publish,
      AttributesRule rule, boolean several) {

    static final Target NONE = new Target(null, null, false);

    Target {
      rule = rule == null ? AttributesRule.HTTP_ONLY : rule;
    }

    /** A target whose model was not read: the behaviour before the attributes rule. */
    Target(String connector, TracePointFields.Place place, boolean publish) {
      this(connector, null, place, publish, AttributesRule.HTTP_ONLY, false);
    }

    Target with(AttributesRule read) {
      return new Target(connector, operation, place, publish, read, several);
    }
  }

  /** The connectors whose fields the contract names (section 1, "Fields per connector"). */
  static final Set<String> CONTRACT = Set.of("http", "wsc", "db", "jms", "file", "sftp");

  /** Whether {@code namespace} is a messaging connector whose publish is a producer.send. */
  static boolean isMessaging(String namespace) {
    return MESSAGING.contains(namespace);
  }

  private static final Set<String> MESSAGING = Set.of("jms", "anypoint-mq", "amqp", "vm", "kafka", "ibm-mq");
  /** The keys the scope owns on every one of its events, whatever the event holds. */
  private static final Set<String> KEYS = Set.of("server.service.name", "code.file.path", "code.line.number",
      "messaging.system.name", "http.request.body.size", "http.response.status_code", "http.response.body.size",
      "rpc.system.name", "rpc.status_code", "tenavu.soap.fault.subcode", "db.operation.name",
      "db.response.status_code", "tenavu.db.vendor_code", "tenavu.db.affected_rows", "messaging.destination.name",
      "messaging.message.id", "tenavu.messaging.redelivered", "tenavu.messaging.delivery_count", "file.size");
  private static final String RESPONSE_HEADER_PREFIX = "http.response.header.";
  private static final String HTTP = "http";
  private static final String WSC = "wsc";
  private static final String DB = "db";
  private static final String JMS = "jms";
  /** The db operations whose StatementResult counts the rows they changed; a bulk one does not. */
  private static final Set<String> CHANGES = Set.of("insert", "update", "delete");
  private static final String SOAP_FAULT = "org.mule.soap.api.exception.SoapFaultException";

  /** The names of a class, its superclasses and its interfaces, kept per class: the "class" rule compares them. */
  private static final ClassValue<Set<String>> NAMES = new ClassValue<>() {
    @Override
    protected Set<String> computeValue(Class<?> type) {
      Set<String> names = new HashSet<>();
      add(type, names);
      return Set.copyOf(names);
    }

    /** file:read declares the interface FileAttributes, which LocalFileAttributes implements. */
    private void add(Class<?> type, Set<String> names) {
      for (Class<?> current = type; current != null; current = current.getSuperclass()) {
        if (names.add(current.getName())) {
          for (Class<?> implemented : current.getInterfaces()) {
            add(implemented, names);
          }
        }
      }
    }
  };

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

  /** The end of a call, without the payload before it. */
  TracePointFields.Derived end(Target target, String peer, Result<?, ?> result, Severity severity,
      List<String> headers, Warnings warnings, Object before) {
    return end(target, peer, result, severity, headers, warnings, before, null);
  }

  /**
   * The end of a call that succeeded: client.end, or producer.send for a publish (no result).
   * {@code before} and {@code payloadBefore} are the message's attributes and payload before the
   * call: an operation with a target leaves both as they were, so the same object after the call
   * is an earlier call's.
   */
  TracePointFields.Derived end(Target target, String peer, Result<?, ?> result, Severity severity,
      List<String> headers, Warnings warnings, Object before, Object payloadBefore) {
    Map<String, Object> fields = common(target, peer);
    if (result == null || target.several() || target.connector() == null) {
      return derived(fields);
    }
    Object attributes = result.getAttributes().orElse(null);
    boolean own = isOwn(target, attributes, before);
    String operation = target.operation();
    switch (target.connector()) {
      case HTTP -> {
        if (own) {
          response(result, attributes, severity, headers, fields, warnings);
        }
      }
      case WSC -> {
        if (own) {
          transportStatus(attributes, fields, warnings);
        }
      }
      // The count is in the result object, not the payload's data (contract section 1, "Light").
      case DB -> {
        Object output = result.getOutput();
        if (CHANGES.contains(operation) && (payloadBefore == null || output != payloadBefore)) {
          Object rows = reader.read(output, "getAffectedRows", "tenavu.db.affected_rows", warnings);
          put(fields, "tenavu.db.affected_rows", whole(rows, 0));
        }
      }
      case JMS -> {
        if (own && "consume".equals(operation)) {
          consumed(attributes, fields, warnings);
        }
      }
      case "file", "sftp" -> {
        if (own && "read".equals(operation)) {
          put(fields, "file.size", whole(reader.read(attributes, "getSize", "file.size", warnings), 0));
        }
      }
      default -> {
        // Another connector: the contract names no field of its own.
      }
    }
    return derived(fields);
  }

  /**
   * The end of a call with the status the HTTP connector notified, where the message does not
   * hold it: with a target, the response's attributes reach no one (CE 4.9.0).
   */
  static TracePointFields.Derived notified(TracePointFields.Derived end, Integer status) {
    Integer usable = status(status);
    if (usable != null && !end.fields().containsKey("http.response.status_code")) {
      Map<String, Object> fields = new LinkedHashMap<>(end.fields());
      fields.put("http.response.status_code", usable);
      return derived(fields);
    }
    return end;
  }

  /** The end of a call that failed: what the scope knows without the result, and what the error holds. */
  TracePointFields.Derived failed(Target target, String peer, Throwable error, Warnings warnings) {
    return failed(target, peer, error, Severity.ERROR, List.of(), warnings);
  }

  /**
   * The same, read for {@code severity}: at DEBUG the response headers of a failed HTTP call too,
   * which only the extra line of a debug session reads (the event itself is at ERROR).
   */
  TracePointFields.Derived failed(Target target, String peer, Throwable error, Severity severity,
      List<String> headers, Warnings warnings) {
    Map<String, Object> fields = common(target, peer);
    if (error == null || target.several() || target.connector() == null) {
      return derived(fields);
    }
    switch (target.connector()) {
      case HTTP -> {
        // The failed response's own attributes: never those the message held before the call.
        ErrorMessageAwareException failed = cause(error, ErrorMessageAwareException.class);
        Message message = failed == null ? null : failedMessage(failed);
        Object attributes = message == null || message.getAttributes() == null
            ? null : message.getAttributes().getValue();
        put(fields, "http.response.status_code",
            status(reader.read(attributes, "getStatusCode", "http.response.status_code", warnings)));
        if (severity.isDiagnostic() && reader.read(attributes, "getHeaders", "http.response.body.size",
            warnings) instanceof Map<?, ?> received) {
          responseHeaders(received, headers, fields);
        }
      }
      case WSC -> fault(namedCause(error, SOAP_FAULT), fields, warnings);
      case DB -> {
        SQLException sql = cause(error, SQLException.class);
        if (sql != null) {
          codes(sql, fields, warnings);
        }
      }
      default -> {
        // JMS, File, SFTP and the others: the error type alone (contract section 1).
      }
    }
    return derived(fields);
  }

  /**
   * Whether the attributes after the call are its own, by the target's rule. The attributes the
   * message held before the call are never the call's own: an operation with a target leaves
   * them as they were.
   */
  static boolean isOwn(Target target, Object attributes, Object before) {
    if (attributes == null) {
      return false;
    }
    boolean another = attributes != before;
    return switch (target.rule().kind()) {
      case NEVER -> false;
      case CLASS -> another && NAMES.get(attributes.getClass()).contains(target.rule().className());
      // A message with no attributes before the call: whatever the call leaves is its own.
      case IDENTITY -> another;
      case HTTP_ONLY -> another && HTTP.equals(target.connector());
    };
  }

  /** The SQLSTATE and the vendor code; never the message, which repeats the row and the statement. */
  static void codes(SQLException sql, Map<String, Object> fields, Warnings warnings) {
    // A driver's getter may throw: that field alone is left out, the event is still written.
    try {
      String state = sql.getSQLState();
      put(fields, "db.response.status_code", state == null || state.isEmpty() ? null : state);
    } catch (RuntimeException e) {
      unreadable("db.response.status_code", e, warnings);
    }
    try {
      int code = sql.getErrorCode();
      put(fields, "tenavu.db.vendor_code", code == 0 ? null : code);
    } catch (RuntimeException e) {
      unreadable("tenavu.db.vendor_code", e, warnings);
    }
  }

  private static void unreadable(String field, RuntimeException e, Warnings warnings) {
    warnings.warn(field, "context", field + " is left out: it could not be read (" + e.getClass().getName() + ")");
  }

  private void response(Result<?, ?> result, Object attributes, Severity severity, List<String> headers,
      Map<String, Object> fields, Warnings warnings) {
    put(fields, "http.response.status_code",
        status(reader.read(attributes, "getStatusCode", "http.response.status_code", warnings)));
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
      responseHeaders(received, headers, fields);
    }
  }

  private static void responseHeaders(Map<?, ?> received, List<String> headers, Map<String, Object> fields) {
    for (String name : headers) {
      // A floor name never goes through, even when the list names it.
      List<String> values = DataPolicy.isFloorName(name) ? List.of() : ContextReader.header(received, name);
      if (!values.isEmpty()) {
        fields.put(RESPONSE_HEADER_PREFIX + name, new ArrayList<>(values));
      }
    }
  }

  /** WSC: the transport's status, the entry statusCode of getAdditionalTransportData, as text. */
  private void transportStatus(Object attributes, Map<String, Object> fields, Warnings warnings) {
    if (reader.read(attributes, "getAdditionalTransportData", "http.response.status_code", warnings)
        instanceof Map<?, ?> data) {
      try {
        if (data.get("statusCode") instanceof String text) {
          put(fields, "http.response.status_code", status(Integer.valueOf(text.trim())));
        }
      } catch (RuntimeException e) {
        // Not a whole number, or a map that cannot be read: no status.
      }
    }
  }

  /** JMS consume: the destination, the id, the redelivered flag and the delivery count; never user properties. */
  private void consumed(Object attributes, Map<String, Object> fields, Warnings warnings) {
    Object headers = reader.read(attributes, "getHeaders", "messaging.message.id", warnings);
    Object destination = reader.read(headers, "getJMSDestination", "messaging.destination.name", warnings);
    put(fields, "messaging.destination.name",
        reader.text(destination, "getDestination", "messaging.destination.name", warnings));
    put(fields, "messaging.message.id", reader.text(headers, "getJMSMessageID", "messaging.message.id", warnings));
    if (reader.read(headers, "getJMSRedelivered", "tenavu.messaging.redelivered", warnings) instanceof Boolean flag) {
      fields.put("tenavu.messaging.redelivered", flag);
    }
    Object properties = reader.read(attributes, "getProperties", "tenavu.messaging.delivery_count", warnings);
    Object jmsx = reader.read(properties, "getJmsxProperties", "tenavu.messaging.delivery_count", warnings);
    put(fields, "tenavu.messaging.delivery_count",
        whole(reader.read(jmsx, "getJmsxDeliveryCount", "tenavu.messaging.delivery_count", warnings), 1));
  }

  /** WSC: the local parts of a fault's code and first subcode; never its reason or detail. */
  private void fault(Throwable fault, Map<String, Object> fields, Warnings warnings) {
    if (fault == null) {
      return;
    }
    put(fields, "rpc.status_code", local(reader.read(fault, "getFaultCode", "rpc.status_code", warnings)));
    Object subcode = reader.read(fault, "getSubCode", "tenavu.soap.fault.subcode", warnings);
    put(fields, "tenavu.soap.fault.subcode",
        local(subcode instanceof Optional<?> optional ? optional.orElse(null) : subcode));
  }

  private static String local(Object code) {
    return code instanceof QName name && !name.getLocalPart().isEmpty() ? name.getLocalPart() : null;
  }

  private static Message failedMessage(ErrorMessageAwareException failed) {
    try {
      return failed.getErrorMessage();
    } catch (RuntimeException e) {
      return null;
    }
  }

  /** The first cause of that type, the error itself included, at most CAUSE_LIMIT deep. */
  private static <T> T cause(Throwable error, Class<T> type) {
    Throwable current = error;
    for (int depth = 0; current != null && depth < OutboundCall.CAUSE_LIMIT; depth++) {
      if (type.isInstance(current)) {
        return type.cast(current);
      }
      Throwable next = current.getCause();
      current = next == current ? null : next;
    }
    return null;
  }

  /** The first cause whose class, or a superclass, has that name: a connector's class, in its own loader. */
  private static Throwable namedCause(Throwable error, String className) {
    Throwable current = error;
    for (int depth = 0; current != null && depth < OutboundCall.CAUSE_LIMIT; depth++) {
      if (NAMES.get(current.getClass()).contains(className)) {
        return current;
      }
      Throwable next = current.getCause();
      current = next == current ? null : next;
    }
    return null;
  }

  private static Map<String, Object> common(Target target, String peer) {
    Map<String, Object> fields = new LinkedHashMap<>();
    String connector = target.connector();
    put(fields, "tenavu.connector", connector);
    put(fields, "server.service.name", peer == null || peer.isEmpty() ? null : peer);
    TracePointFields.Place place = target.place();
    if (place != null) {
      put(fields, "tenavu.component.path", place.path());
      put(fields, "code.file.path", place.file());
      put(fields, "code.line.number", place.line());
    }
    if (target.publish()) {
      fields.put("messaging.system.name", connector);
      // A publish writes producer.send, with no field per connector (contract section 1).
      return fields;
    }
    // Known before the call (contract section 1, "Fields per connector").
    String operation = target.operation();
    if (WSC.equals(connector)) {
      fields.put("rpc.system.name", "soap");
    } else if (DB.equals(connector) && operation != null && !operation.isEmpty()) {
      fields.put("db.operation.name", operation);
    } else if (JMS.equals(connector) && "consume".equals(operation)) {
      fields.put("messaging.system.name", JMS);
    }
    return fields;
  }

  private static TracePointFields.Derived derived(Map<String, Object> fields) {
    return new TracePointFields.Derived(fields, null, List.of(), KEYS, RESPONSE_HEADER_PREFIX, null);
  }

  /** An HTTP status from 100 to 599; null for anything else. */
  private static Integer status(Object status) {
    return status instanceof Integer code && code >= 100 && code <= 599 ? code : null;
  }

  /** A whole number of at least {@code minimum}, as a Long; null for anything else. */
  private static Long whole(Object value, long minimum) {
    if (value instanceof Integer || value instanceof Long || value instanceof Short || value instanceof Byte) {
      long number = ((Number) value).longValue();
      return number >= minimum ? number : null;
    }
    return null;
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
