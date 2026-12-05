/*
 * The DataWeave functions of the business key. Each test is named after a scenario of the
 * business-trail spec.
 */
package com.tenavu.logger;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class TraceFunctionsTest {

  private final TraceFunctions functions = new TraceFunctions();

  @Test
  @DisplayName("Sent")
  void sent() {
    assertEquals(Map.of("x-tenavu-business-key", "ORD-1"), functions.businessHeaders(" ORD-1\t"));
    assertEquals(Map.of("tenavu_business_key", "1042"), functions.businessProperties(1042.0));
  }

  @Test
  @DisplayName("Nothing to send")
  void nothingToSend() {
    List<Object> values = Arrays.asList(null, "", "jane@example.com", "4111111111111111", "A\r\nB", "A\nB",
        "pedido-ção", "k".repeat(129), Map.of("id", 1), List.of(1), 1.5, new Object() {
          @Override
          public String toString() {
            throw new IllegalStateException("synthetic");
          }
        });
    for (Object value : values) {
      assertEquals(Map.of(), functions.businessHeaders(value));
      assertEquals(Map.of(), functions.businessProperties(value));
    }
    // A string that cannot be read raises nothing either.
    CharSequence broken = new CharSequence() {
      @Override
      public int length() {
        return 1;
      }

      @Override
      public char charAt(int index) {
        throw new IllegalStateException("synthetic");
      }

      @Override
      public CharSequence subSequence(int start, int end) {
        throw new IllegalStateException("synthetic");
      }

      @Override
      public String toString() {
        throw new IllegalStateException("synthetic");
      }
    };
    assertEquals(Map.of(), functions.businessHeaders(broken));
  }
}
