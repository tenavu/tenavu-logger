/*
 * The README's "Dependencies" table equals the libraries bundled with the connector. Why: users
 * check it against their security reports, and a version bump changes only pom.xml.
 */
package com.tenavu.logger;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.xpath.XPath;
import javax.xml.xpath.XPathConstants;
import javax.xml.xpath.XPathFactory;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

class BundledLibrariesTest {

  private static final Pattern ROW =
      Pattern.compile("^\\| \\[`([^`:]+:[^`]+)`\\]\\([^)]*\\) \\| ([^ |]+) \\|", Pattern.MULTILINE);

  @Test
  @DisplayName("The README lists every bundled library with its version")
  void readmeListsTheBundledLibraries() throws Exception {
    assertEquals(compileDependencies(), readmeTable());
  }

  private static Map<String, String> readmeTable() throws Exception {
    String readme = Files.readString(Path.of("README.md"));
    int start = readme.indexOf("\n## Dependencies\n");
    String section = readme.substring(start, readme.indexOf("\n## ", start + 1));
    Map<String, String> libraries = new TreeMap<>();
    Matcher row = ROW.matcher(section);
    while (row.find()) {
      libraries.put(row.group(1), row.group(2));
    }
    return libraries;
  }

  /** The direct dependencies without a scope, or with scope compile, properties resolved. */
  private static Map<String, String> compileDependencies() throws Exception {
    Document pom = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(Path.of("pom.xml").toFile());
    XPath xpath = XPathFactory.newInstance().newXPath();
    NodeList dependencies = (NodeList) xpath.evaluate(
        "/project/dependencies/dependency[not(scope) or scope='compile']", pom, XPathConstants.NODESET);
    Map<String, String> libraries = new TreeMap<>();
    for (int i = 0; i < dependencies.getLength(); i++) {
      Node dependency = dependencies.item(i);
      String version = xpath.evaluate("version", dependency);
      if (version.startsWith("${")) {
        version = xpath.evaluate("/project/properties/*[name()='" + version.substring(2, version.length() - 1) + "']", pom);
      }
      libraries.put(xpath.evaluate("groupId", dependency) + ":" + xpath.evaluate("artifactId", dependency), version);
    }
    return libraries;
  }
}
