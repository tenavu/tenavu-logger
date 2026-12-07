/*
 * The extension Mule applications declare. Why: it fixes the public names (extension, XML
 * prefix and namespace), which cannot change after the first publication. Its one configuration
 * element, tenavu-logger:config, is optional and holds the settings an application gives; the data
 * policy stays a file on the classpath (ADR 1).
 */
package com.tenavu.logger;

import com.tenavu.logger.internal.TenavuLoggerConfig;

import org.mule.runtime.extension.api.annotation.Configurations;
import org.mule.runtime.extension.api.annotation.ExpressionFunctions;
import org.mule.runtime.extension.api.annotation.Extension;
import org.mule.runtime.extension.api.annotation.Operations;
import org.mule.runtime.extension.api.annotation.dsl.xml.Xml;
import org.mule.sdk.api.annotation.JavaVersionSupport;
import org.mule.sdk.api.meta.JavaVersion;

/** Structured logging following the tenavu contract. */
@Extension(name = "Tenavu Logger", vendor = "Tenavu")
// Set explicitly: the default namespace would be under mulesoft.org.
@Xml(prefix = "tenavu-logger", namespace = "http://tenavu.com/schema/mule/tenavu-logger")
@JavaVersionSupport({JavaVersion.JAVA_17})
@Configurations(TenavuLoggerConfig.class)
@Operations(LogOperations.class)
@ExpressionFunctions(TraceFunctions.class)
public class TenavuLoggerExtension {
}
