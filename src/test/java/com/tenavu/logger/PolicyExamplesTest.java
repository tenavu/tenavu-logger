package com.tenavu.logger;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.tenavu.logger.internal.policy.DataPolicy;
import com.tenavu.logger.internal.policy.Masked;
import com.tenavu.logger.internal.policy.Section;

import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** The policy examples of the README: the same files, and the values the README shows. */
class PolicyExamplesTest {

  private static String mask(String example) throws Exception {
    Map<String, Object> input = new LinkedHashMap<>();
    input.put("orderId", "A-1001");
    input.put("amount", 25.5);
    input.put("nickname", "Janey");
    input.put("loyaltyId", "LOY-778899");
    URL folder = Path.of("src/test/resources/policy-examples", example).toUri().toURL();
    try (URLClassLoader classpath = new URLClassLoader(new URL[] {folder}, null)) {
      Map<String, String> properties = Map.of("tenavu.policy.hash_key", "synthetic-key-for-the-example");
      DataPolicy policy = DataPolicy.load(classpath, name -> Optional.ofNullable(properties.get(name)));
      Masked masked = policy.mask(Section.CONTENT, input);
      return String.valueOf(masked);
    }
  }

  @Test
  @DisplayName("each policy example of the README masks as the README shows")
  void examples() throws Exception {
    assertEquals("Masked[value={orderId=A-1001, amount=25.5, nickname=[REDACTED]},"
        + " paths=[content.nickname, content.loyaltyId]]", mask("field"));
    assertEquals("Masked[value={orderId=A-1001, amount=25.5, nickname=Janey,"
        + " loyaltyId=hmac:7892a01aa586820a0fe0c3f2395089de}, paths=[content.loyaltyId]]", mask("hash"));
    assertEquals("Masked[value={orderId=A-1001, amount=25.5, nickname=[REDACTED], loyaltyId=[REDACTED]},"
        + " paths=[content.nickname, content.loyaltyId]]", mask("strict"));
    assertEquals(mask("field"), mask("company"));
    assertEquals(mask("strict"), mask("pack"));
  }
}
