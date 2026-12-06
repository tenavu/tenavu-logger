/*
 * The maps of business keys. Each test is named after a scenario of the business-trail spec.
 */
package com.tenavu.logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class BusinessKeysTest {

  private final List<String> warnings = new ArrayList<>();
  private final Warnings sink = (field, rule, message) -> warnings.add(field + "|" + rule);
  private final BusinessKeys keys = new BusinessKeys();

  @Test
  @DisplayName("Ended executions do not evict a live one")
  void endedDoNotEvictALiveOne() {
    keys.put("live", "ORD-1", sink);
    for (int i = 0; i < BusinessKeys.LIMIT + 1; i++) {
      keys.put("e-" + i, "k-" + i, sink);
      keys.end("e-" + i);
    }
    assertEquals("ORD-1", keys.find("live"));
    assertEquals(1, keys.size());
    assertEquals(BusinessKeys.ENDED_LIMIT, keys.endedSize());
    // The last ended ones are still found, as an async block needs.
    assertEquals("k-" + BusinessKeys.LIMIT, keys.find("e-" + BusinessKeys.LIMIT));
    assertNull(keys.find("e-0"));
    assertEquals(List.of(), warnings);
  }

  @Test
  @DisplayName("End in a referenced flow")
  void endInAReferencedFlow() {
    keys.put("uuid_6869009", "ORD-1", sink);
    assertEquals("ORD-1", keys.end("uuid_6869009_62091706"));
    assertEquals(0, keys.size());
    assertEquals(1, keys.endedSize());
    assertEquals("ORD-1", keys.find("uuid_6869009"));
    // A second end finds it among the ended ones and moves nothing.
    assertEquals("ORD-1", keys.end("uuid_6869009"));
    assertEquals(1, keys.endedSize());
    // A new start of the same event takes it out of the ended ones.
    keys.put("uuid_6869009", "ORD-2", sink);
    assertEquals("ORD-2", keys.find("uuid_6869009"));
    assertEquals(0, keys.endedSize());
    assertEquals(1, keys.size());
  }

  @Test
  @DisplayName("Bounded")
  void bounded() {
    for (int i = 0; i < BusinessKeys.LIMIT; i++) {
      keys.put("e-" + i, "k", sink);
    }
    // The first is used again, so the second is the least recently used.
    assertEquals("k", keys.find("e-0"));
    keys.put("e-more", "k", sink);
    keys.put("e-and-more", "k", sink);
    assertEquals(BusinessKeys.LIMIT, keys.size());
    assertNull(keys.find("e-1"));
    assertNull(keys.find("e-2"));
    assertEquals("k", keys.find("e-0"));
    assertEquals(List.of("tenavu.business.key|keys-full"), warnings);
  }

  @Test
  @DisplayName("Caller of a referenced flow: a key is found by the event and its children only")
  void nearestAncestor() {
    keys.put("a_1_2", "child", sink);
    assertNull(keys.find("a_1"));
    keys.put("a", "root", sink);
    assertEquals("root", keys.find("a_1"));
    assertEquals("child", keys.find("a_1_2_3"));
    assertNull(keys.find("b"));
    assertNull(keys.find(null));
    keys.put(null, "ignored", sink);
    assertEquals(2, keys.size());
  }

  @Test
  @DisplayName("A client mark is carried beside the key, in the same bounded memory")
  void clientMark() {
    keys.mark("a", "client-1", sink);
    assertNull(keys.find("a"));
    assertEquals("client-1", keys.client("a_1_2"));
    keys.put("a", "ORD-1", sink);
    assertEquals("ORD-1", keys.find("a_1"));
    assertEquals("client-1", keys.client("a_1"));
    assertEquals(1, keys.size());
    // An end moves both to the ended ones, where an async block still finds them.
    assertEquals("ORD-1", keys.end("a"));
    assertEquals(0, keys.size());
    assertEquals("client-1", keys.client("a_3"));
    assertNull(keys.client("b"));
    // The mark alone is moved when no key is in progress.
    keys.mark("c", "client-2", sink);
    assertNull(keys.end("c"));
    assertEquals(0, keys.size());
    assertEquals("client-2", keys.client("c"));
    for (int i = 0; i < BusinessKeys.LIMIT + 1; i++) {
      keys.mark("m" + i, "x", sink);
    }
    assertEquals(BusinessKeys.LIMIT, keys.size());
    assertNull(keys.client("m0"));
  }

  @Test
  @DisplayName("A mark nearer than the key goes with it at the end")
  void markNearerThanTheKey() {
    // A hand-written server.start in a referenced flow, with a matching client_id and no key; the root holds one.
    keys.put("r", "ORD-9", sink);
    keys.mark("r_1", "client-1", sink);
    assertEquals(2, keys.size());
    assertEquals("ORD-9", keys.end("r_1"));
    assertEquals(0, keys.size());
    assertEquals(2, keys.endedSize());
    // Still found by an async block that logs after the end.
    assertEquals("client-1", keys.client("r_1_4"));
    assertEquals("ORD-9", keys.find("r_1_4"));
  }

  @Test
  @DisplayName("The full-map warning says keys and marks")
  void fullMapWarning() {
    java.util.List<String> texts = new java.util.ArrayList<>();
    BusinessKeys full = new BusinessKeys();
    for (int i = 0; i < BusinessKeys.LIMIT + 1; i++) {
      full.mark("f" + i, "x", (field, rule, message) -> texts.add(message));
    }
    assertEquals(1, texts.size());
    assertTrue(texts.get(0).contains("client marks"), texts.get(0));
  }
}
