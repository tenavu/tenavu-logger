/*
 * The object the runtime builds from META-INF/org/mule/runtime/core/config/registry-bootstrap.properties,
 * whether or not the application has an element of the extension (ADR 10): the automatic events'
 * entry. With both switches off it requires nothing. With one on it loads the
 * properties and the data policy as the operations do, listens to pipeline notifications for the
 * flows, and intercepts the calls and APIkit routers. A log-request in a global error handler is
 * intercepted whatever the switches, to hand it its error (ADR 11). How to use: set
 * tenavu.trace.flows.enabled or tenavu.trace.calls.enabled to true. What can go wrong: a wrong
 * property or a policy that cannot load fails the deployment; a runtime that stops loading the
 * file writes nothing, and the sign is the missing line at deployment.
 */
package com.tenavu.logger;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;

import javax.inject.Inject;

import org.mule.runtime.api.component.ComponentIdentifier;
import org.mule.runtime.api.component.ConfigurationProperties;
import org.mule.runtime.api.component.location.ComponentLocation;
import org.mule.runtime.api.component.location.ConfigurationComponentLocator;
import org.mule.runtime.api.i18n.I18nMessageFactory;
import org.mule.runtime.api.interception.InterceptionAction;
import org.mule.runtime.api.interception.InterceptionEvent;
import org.mule.runtime.api.interception.ProcessorInterceptor;
import org.mule.runtime.api.interception.ProcessorInterceptorFactory;
import org.mule.runtime.api.interception.ProcessorParameterValue;
import org.mule.runtime.api.lifecycle.Disposable;
import org.mule.runtime.api.lifecycle.Initialisable;
import org.mule.runtime.api.lifecycle.InitialisationException;
import org.mule.runtime.api.notification.ExtensionNotification;
import org.mule.runtime.api.notification.ExtensionNotificationListener;
import org.mule.runtime.api.notification.NotificationListener;
import org.mule.runtime.api.notification.NotificationListenerRegistry;
import org.mule.runtime.api.notification.PipelineMessageNotification;
import org.mule.runtime.api.notification.PipelineMessageNotificationListener;
import org.mule.runtime.core.api.MuleContext;

/** Registers the automatic events. Public: the runtime instantiates it. */
public class AutomaticRegistration implements Initialisable, Disposable, ProcessorInterceptorFactory {

  @Inject
  ConfigurationProperties properties;

  @Inject
  ConfigurationComponentLocator locator;

  /** For the application's class loader (ADR 1), the default error handler and the extension models. */
  @Inject
  MuleContext muleContext;

  @Inject
  NotificationListenerRegistry notifications;

  /** Both null while their switch is off. */
  private volatile AutomaticFlows flows;
  private volatile AutomaticCalls calls;
  private NotificationListener<PipelineMessageNotification> flowListener;
  private NotificationListener<ExtensionNotification> responseListener;

  @Override
  public void initialise() throws InitialisationException {
    Automatic automatic;
    try {
      automatic = Automatic.of(properties::resolveStringProperty);
    } catch (IllegalArgumentException e) {
      throw failure("tenavu-logger: " + e.getMessage(), e);
    }
    if (!automatic.on()) {
      return;
    }
    Shared.Loaded loaded;
    try {
      loaded = Shared.of(properties::resolveStringProperty, muleContext, locator);
    } catch (IllegalStateException e) {
      throw failure(e.getMessage(), e);
    }
    if (automatic.flows()) {
      flows = new AutomaticFlows(loaded, automatic.exclude(),
          () -> FlowModel.read(locator, muleContext.getConfiguration().getDefaultErrorHandlerName()),
          Shared.EXECUTIONS, Shared.STARTS, Shared.KEYS, Shared.CATEGORIES, TracePointFields.places(() -> locator),
          Shared.DEBUG);
      flowListener = listener(flows);
      notifications.registerListener(flowListener);
    }
    if (automatic.calls()) {
      calls = new AutomaticCalls(loaded, automatic.connectors(), properties::resolveStringProperty,
          this::extensions, location -> FlowModel.parameters(locator, location.getLocation()),
          location -> FlowModel.written(locator, location.getLocation()), Shared.KEYS,
          Shared.CATEGORIES, Shared.STARTS, Shared.DEBUG).flows(HandlerFlow.flows(() -> locator));
      if (automatic.connectors().contains("http")) {
        responseListener = listener(calls);
        notifications.registerListener(responseListener);
      }
    }
    Shared.LOG.info("tenavu-logger: automatic events are on for {}{}{}", automatic.flows() ? "flows" : "",
        automatic.flows() && automatic.calls() ? " and " : "",
        automatic.calls() ? "the calls of " + String.join(", ", automatic.connectors().stream().sorted().toList())
            : "");
  }

  private InitialisationException failure(String message, Throwable cause) {
    return new InitialisationException(I18nMessageFactory.createStaticMessage(message), cause, this);
  }

  private static NotificationListener<PipelineMessageNotification> listener(AutomaticFlows flows) {
    // An anonymous class: the registry reads the notification type from the listener's interface.
    return new PipelineMessageNotificationListener<PipelineMessageNotification>() {
      @Override
      public void onNotification(PipelineMessageNotification notification) {
        int action = notification.getAction().getActionId();
        Exception error = notification.getException();
        if (action == PipelineMessageNotification.PROCESS_START) {
          flows.started(notification.getResourceIdentifier(), notification.getEvent());
        } else if (action == PipelineMessageNotification.PROCESS_END
            || action == PipelineMessageNotification.PROCESS_COMPLETE && error != null) {
          // The first of the two: a failed flow has no PROCESS_END.
          flows.ended(notification.getResourceIdentifier(), notification.getEvent(), error != null);
        }
      }
    };
  }

  /** The HTTP connector's notification of a response, for the status of a targeted request. */
  private static NotificationListener<ExtensionNotification> listener(AutomaticCalls calls) {
    return new ExtensionNotificationListener() {
      /** Every response of the application passes here: a failure is said once. */
      private final AtomicBoolean unread = new AtomicBoolean();

      @Override
      public void onNotification(ExtensionNotification notification) {
        try {
          if ("REQUEST_COMPLETE".equals(notification.getAction().getIdentifier()) && notification.getData() != null) {
            calls.response(notification.getEvent().getContext().getId(),
                notification.getComponent().getLocation().getLocation(), notification.getData().getValue());
          }
        } catch (RuntimeException | LinkageError e) {
          // The call's end is then written without a status.
          if (unread.compareAndSet(false, true)) {
            Shared.warn("tenavu-logger: a notification could not be read ({})", e.getClass().getName());
          }
        }
      }
    };
  }

  @SuppressWarnings("deprecation")
  private Iterable<org.mule.runtime.api.meta.model.ExtensionModel> extensions() {
    return muleContext.getExtensionManager().getExtensions();
  }

  @Override
  public boolean intercept(ComponentLocation location) {
    try {
      // Also with the automatic events off: a scope there takes its error from here (HandlerFlow).
      if (AutomaticCalls.isScope(location) && HandlerFlow.inHandler(location)) {
        return true;
      }
      AutomaticCalls tracing = calls;
      if (tracing != null && (tracing.traces(location) || AutomaticCalls.inScope(location)
          || AutomaticCalls.isScope(location))) {
        return true;
      }
      return flows != null && isRouter(location);
    } catch (RuntimeException | LinkageError e) {
      Shared.warn("tenavu-logger: a processor is not intercepted ({})", e.getClass().getName());
      return false;
    }
  }

  private static boolean isRouter(ComponentLocation location) {
    ComponentIdentifier identifier = location.getComponentIdentifier().getIdentifier();
    return FlowModel.isRouter(identifier.getNamespace(), identifier.getName());
  }

  @Override
  public ProcessorInterceptor get() {
    return new Interceptor();
  }

  @Override
  public void dispose() {
    if (flowListener != null) {
      notifications.unregisterListener(flowListener);
      // A held start is written rather than lost with the application.
      Shared.EXECUTIONS.drain();
    }
    if (responseListener != null) {
      notifications.unregisterListener(responseListener);
    }
  }

  /** No state of its own: the runtime shares an instance among executions. */
  private final class Interceptor implements ProcessorInterceptor {

    /** Declared with after: with around alone a failed operation gives no error (CE 4.9.0). */
    @Override
    public void before(ComponentLocation location, Map<String, ProcessorParameterValue> parameters,
        InterceptionEvent event) {
      // Nothing to do before.
    }

    @Override
    public void after(ComponentLocation location, InterceptionEvent event, Optional<Throwable> thrown) {
      // Nothing.
    }

    @Override
    public CompletableFuture<InterceptionEvent> around(ComponentLocation location,
        Map<String, ProcessorParameterValue> parameters, InterceptionEvent event, InterceptionAction action) {
      AutomaticFlows routing = flows;
      AutomaticCalls tracing = calls;
      boolean call = false;
      String routed = null;
      String scope = null;
      String handling = null;
      Object error = null;
      try {
        if (AutomaticCalls.isScope(location) && HandlerFlow.inHandler(location)) {
          error = event.getError().orElse(null);
          handling = event.getContext().getId();
        }
        if (tracing != null) {
          if (AutomaticCalls.isScope(location)) {
            scope = event.getContext().getId();
          }
          if (AutomaticCalls.inScope(location)) {
            tracing.scope(event.getContext().getId());
          }
          call = tracing.traces(location);
        }
        if (routing != null && isRouter(location)) {
          routed = event.getContext().getId();
          routing.routing(routed);
        }
      } catch (RuntimeException | StackOverflowError | LinkageError e) {
        Shared.warn("tenavu-logger: a processor could not be traced ({})", e.getClass().getName());
      }
      CompletableFuture<InterceptionEvent> proceeding = handling != null
          ? HandlerFlow.handing(handling, error, action::proceed)
          : call ? tracing.around(location, parameters, event, action) : action.proceed();
      if (scope != null) {
        String ended = scope;
        // Only forgets ids: it cannot throw.
        proceeding = Completions.after(proceeding, (result, thrown) -> tracing.scopeEnded(ended));
      }
      if (routed == null) {
        return proceeding;
      }
      String id = routed;
      return Completions.after(proceeding, (result, thrown) -> {
        try {
          routing.routed(id);
        } catch (RuntimeException | StackOverflowError | LinkageError e) {
          Shared.warn("tenavu-logger: a held start could not be written ({})", e.getClass().getName());
        }
      });
    }
  }
}
