/*
 * Test code of this application only. Why: to show that the extension's own class loader does
 * not see a file of a company jar, which is why the connector reads through the application's
 * loader (ADR 1). It reaches the plugin's loader through the runtime's internals: a new runtime
 * version may need it adjusted.
 */
package probe;

import java.lang.reflect.Method;
import java.util.List;

public final class ClassLoaderProbe {

  private ClassLoaderProbe() {
  }

  /** Whether the application's loader and tenavu-logger's plugin loader find the resource. */
  public static String seenBy(String resource) throws ReflectiveOperationException {
    ClassLoader application = ClassLoaderProbe.class.getClassLoader();
    Object region = application.getParent();
    Method plugins = region.getClass().getMethod("getArtifactPluginClassLoaders");
    for (Object plugin : (List<?>) plugins.invoke(region)) {
      Method id = plugin.getClass().getMethod("getArtifactId");
      if (String.valueOf(id.invoke(plugin)).endsWith("/plugin/Tenavu Logger")) {
        ClassLoader loader = (ClassLoader) plugin.getClass().getMethod("getClassLoader").invoke(plugin);
        // The control: it is the extension's loader only if it has the extension's own class.
        loader.loadClass("com.tenavu.logger.LogOperations");
        return "application=" + (application.getResource(resource) != null)
            + " extension=" + (loader.getResource(resource) != null);
      }
    }
    throw new IllegalStateException("No plugin class loader of tenavu-logger");
  }
}
