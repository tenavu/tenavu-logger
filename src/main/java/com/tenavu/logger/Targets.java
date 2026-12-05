/*
 * The operation each log-request scope wraps and how its attributes are read, found at the
 * scope's first execution and then kept (design.md). Why a class of its own: the locations and
 * the extension model come through suppliers, so "read once" and every failure are tested
 * without a runtime. What can go wrong: nothing is thrown; a scope whose locations cannot be read
 * has no target, and one whose model cannot be read gets AttributesRule.HTTP_ONLY.
 */
package com.tenavu.logger;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

import org.mule.runtime.api.component.location.ComponentLocation;
import org.mule.runtime.api.meta.model.ExtensionModel;

/** One target per scope path. */
final class Targets {

  private final Supplier<? extends Collection<ComponentLocation>> locations;
  private final Supplier<? extends Iterable<ExtensionModel>> extensions;
  private final Map<String, CallFields.Target> found = new ConcurrentHashMap<>();

  Targets(Supplier<? extends Collection<ComponentLocation>> locations,
      Supplier<? extends Iterable<ExtensionModel>> extensions) {
    this.locations = locations;
    this.extensions = extensions;
  }

  /**
   * The target of the scope at {@code scopePath}, looked up once: other executions of the same
   * scope wait for it; a scope that wraps several operations is warned about once.
   */
  CallFields.Target of(String scopePath, Warnings warnings) {
    return found.computeIfAbsent(scopePath, path -> find(path, warnings));
  }

  private CallFields.Target find(String path, Warnings warnings) {
    CallFields.Target target;
    try {
      target = Wrapped.find(path, List.copyOf(locations.get()));
    } catch (RuntimeException | LinkageError e) {
      return CallFields.Target.NONE;
    }
    if (target.connector() == null) {
      return target;
    }
    if (target.several()) {
      warnings.warn("log-request", "several", "log-request at " + path + " wraps more than one operation of"
          + " http, wsc, db, jms, file or sftp: its events hold only the fields known before the call");
    }
    AttributesRule rule;
    try {
      rule = AttributesRule.of(extensions.get(), target.connector(), target.operation());
    } catch (RuntimeException | LinkageError e) {
      rule = AttributesRule.HTTP_ONLY;
    }
    return target.with(rule);
  }
}
