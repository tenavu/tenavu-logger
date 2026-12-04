/*
 * The pinned log-event schema of the contract. Why: unit and integration tests check every
 * event against the same copy.
 */
package com.tenavu.logger;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.networknt.schema.InputFormat;
import com.networknt.schema.Schema;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SpecificationVersion;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

final class EventSchema {

  /** Fails on a duplicated key and on anything after the object. */
  private static final ObjectMapper JSON = new ObjectMapper()
      .enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
      .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
  private static final Schema SCHEMA = load();

  private EventSchema() {
  }

  private static Schema load() {
    try {
      return SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12)
          .getSchema(Files.readString(Path.of("src/test/resources/contract/schemas/log-event.schema.json")));
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  /** Parses one line and fails unless it is a valid event. */
  static JsonNode valid(String line) {
    assertEquals(1, line.lines().count(), "an event is one line");
    try {
      JsonNode event = JSON.readTree(line);
      assertEquals(List.of(), SCHEMA.validate(line, InputFormat.JSON), line);
      return event;
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }
}
