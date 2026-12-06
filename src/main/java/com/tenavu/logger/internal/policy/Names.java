/*
 * Field names as the contract compares them, and the floor's names. Why: "client_secret",
 * "clientSecret" and "Client-Secret" are one name, whatever the locale of the JVM.
 */
package com.tenavu.logger.internal.policy;

import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Contract section 2, "Names" and "Floor". */
final class Names {

  /** Fields with these names are always removed. */
  private static final Set<String> FLOOR = Stream.of(
          "password", "passwd", "pwd", "secret", "client_secret", "token", "access_token",
          "refresh_token", "id_token", "authorization", "proxy_authorization", "cookie",
          "set_cookie", "api_key", "x_api_key", "private_key", "cvv", "cvc", "pin", "track_data")
      .map(Names::normalise)
      .collect(Collectors.toUnmodifiableSet());

  private Names() {
  }

  /** Removes {@code _ - .} and folds {@code A-Z}, and nothing else. */
  static String normalise(String name) {
    StringBuilder out = new StringBuilder(name.length());
    for (int i = 0; i < name.length(); i++) {
      char c = name.charAt(i);
      if (c >= 'A' && c <= 'Z') {
        out.append((char) (c - 'A' + 'a'));
      } else if (c != '_' && c != '-' && c != '.') {
        out.append(c);
      }
    }
    return out.toString();
  }

  static boolean isFloor(String name) {
    return FLOOR.contains(normalise(name));
  }
}
