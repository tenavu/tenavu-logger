/*
 * The lists the editor shows for the fields that take a fixed set of values. Why: a list that
 * differs from the contract's values sends the developer to a value the connector replaces with a
 * warning, and a list that lacks one hides it.
 */
package com.tenavu.logger;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mule.runtime.api.value.Value;
import org.mule.runtime.extension.api.values.ValueProvider;

import com.tenavu.logger.internal.ApiLayerValues;
import com.tenavu.logger.internal.BooleanValues;
import com.tenavu.logger.internal.LevelValues;
import com.tenavu.logger.internal.OutcomeCategoryValues;
import com.tenavu.logger.internal.TracePointValues;

class ValuesTest {

  private static List<String> listed(ValueProvider provider) throws Exception {
    return provider.resolve().stream().map(Value::getId).toList();
  }

  @Test
  @DisplayName("The levels are the contract's, in order of severity")
  void levels() throws Exception {
    assertEquals(Arrays.stream(Severity.values()).map(Enum::name).toList(), listed(new LevelValues()));
  }

  @Test
  @DisplayName("The trace points are those a log writes by hand: the nine less the scope's three")
  void tracePoints() throws Exception {
    Set<String> expected = TracePoints.ALL.stream().filter(point -> !TracePoints.isCall(point))
        .collect(Collectors.toCollection(TreeSet::new));
    assertEquals(expected, new TreeSet<>(listed(new TracePointValues())));
    assertEquals(6, listed(new TracePointValues()).size());
  }

  @Test
  @DisplayName("The outcome categories, the layers and the switches")
  void others() throws Exception {
    assertEquals(List.of("business", "technical"), listed(new OutcomeCategoryValues()));
    assertEquals(List.of("experience", "process", "system"), listed(new ApiLayerValues()));
    assertEquals(List.of("true", "false"), listed(new BooleanValues()));
  }
}
