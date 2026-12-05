/*
 * Fake attribute classes of other connectors: the extension does not see the real ones, and
 * calls their getters by name.
 */
package com.tenavu.logger;

import org.mule.runtime.api.util.MultiMap;

final class Attributes {

  private Attributes() {
  }

  /** The getters of HttpRequestAttributes this extension uses. */
  public static class Http {
    private final String method;
    private final String listenerPath;
    private final String query;
    private final MultiMap<String, String> headers = new MultiMap<>();

    Http(String method, String listenerPath, String query) {
      this.method = method;
      this.listenerPath = listenerPath;
      this.query = query;
    }

    Http header(String name, String... values) {
      for (String value : values) {
        headers.put(name, value);
      }
      return this;
    }

    public String getMethod() {
      return method;
    }

    public String getListenerPath() {
      return listenerPath;
    }

    public String getQueryString() {
      return query;
    }

    public MultiMap<String, String> getHeaders() {
      return headers;
    }
  }

  /** An HTTP object whose getters throw, or that counts how often each is called. */
  public static class Throwing extends Http {
    int calls;

    Throwing() {
      super("GET", "/x", "a=1");
    }

    @Override
    public MultiMap<String, String> getHeaders() {
      calls++;
      throw new IllegalStateException("synthetic secret-value");
    }

    @Override
    public String getQueryString() {
      calls++;
      throw new IllegalStateException("synthetic secret-value");
    }
  }

  /** An HTTP object that counts the calls of the getter only DEBUG needs. */
  public static class Counting extends Http {
    int queryCalls;

    Counting() {
      super("GET", "/x", "a=1");
    }

    @Override
    public String getQueryString() {
      queryCalls++;
      return super.getQueryString();
    }
  }

  /** The attributes of the VM connector. */
  public static class Vm {
    public String getQueueName() {
      return "orders-queue";
    }
  }

  /** Something that is not an HTTP request. */
  public static class Other {
    public String getName() {
      return "other";
    }
  }

  /** The getters of HttpResponseAttributes the scope reads. */
  public static class Response {
    private final int statusCode;
    private final MultiMap<String, String> headers = new MultiMap<>();

    Response(int statusCode) {
      this.statusCode = statusCode;
    }

    Response header(String name, String value) {
      headers.put(name, value);
      return this;
    }

    public int getStatusCode() {
      return statusCode;
    }

    public MultiMap<String, String> getHeaders() {
      return headers;
    }
  }

  /** The getter of SoapAttributes the scope reads: the transport's data, as text. */
  public static class Soap {
    private final java.util.Map<String, String> transport = new java.util.LinkedHashMap<>();

    Soap(String statusCode) {
      if (statusCode != null) {
        transport.put("statusCode", statusCode);
      }
      transport.put("reasonPhrase", "");
    }

    public java.util.Map<String, String> getAdditionalTransportData() {
      return transport;
    }
  }

  /** JmsAttributes: headers, JMSX properties and the user properties the scope never reads. */
  public static class Jms {
    private final Headers headers;
    private final Properties properties;

    Jms(String destination, String messageId, Boolean redelivered, Integer deliveryCount,
        java.util.Map<String, Object> userProperties) {
      this.headers = new Headers(new Destination(destination), messageId, redelivered);
      this.properties = new Properties(new Jmsx(deliveryCount), userProperties);
    }

    public Headers getHeaders() {
      return headers;
    }

    public Properties getProperties() {
      return properties;
    }

    /** JmsHeaders. */
    public record Headers(Destination destination, String messageId, Boolean redelivered) {
      public Destination getJMSDestination() {
        return destination;
      }

      public String getJMSMessageID() {
        return messageId;
      }

      public Boolean getJMSRedelivered() {
        return redelivered;
      }
    }

    /** JmsDestination. */
    public record Destination(String name) {
      public String getDestination() {
        return name;
      }
    }

    /** JmsMessageProperties. */
    public record Properties(Jmsx jmsx, java.util.Map<String, Object> user) {
      public Jmsx getJmsxProperties() {
        return jmsx;
      }

      public java.util.Map<String, Object> getUserProperties() {
        return user;
      }

      public java.util.Map<String, Object> asMap() {
        return user;
      }
    }

    /** JmsxProperties. */
    public record Jmsx(Integer deliveryCount) {
      public Integer getJmsxDeliveryCount() {
        return deliveryCount;
      }
    }
  }

  /** The File connector's FileAttributes, an interface: what file:read declares. */
  public interface FileAttributes {
    long getSize();
  }

  /** AbstractFileAttributes: the size, and the path and name the scope never reads. */
  public static class File implements FileAttributes {
    private final long size;
    private final String path;

    File(long size, String path) {
      this.size = size;
      this.path = path;
    }

    @Override
    public long getSize() {
      return size;
    }

    public String getPath() {
      return path;
    }

    public String getFileName() {
      return path == null ? null : path.substring(path.lastIndexOf('/') + 1);
    }
  }

  /** LocalFileAttributes, a subclass of FileAttributes. */
  public static class LocalFile extends File {
    LocalFile(long size, String path) {
      super(size, path);
    }
  }

  /** The DB connector's StatementResult, which the result's output is. */
  public static class StatementResult {
    private final int affectedRows;

    StatementResult(int affectedRows) {
      this.affectedRows = affectedRows;
    }

    public int getAffectedRows() {
      return affectedRows;
    }
  }
}
