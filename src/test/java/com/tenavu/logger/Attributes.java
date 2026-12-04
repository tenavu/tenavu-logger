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
}
