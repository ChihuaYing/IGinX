/*
 * IGinX - the polystore system with high performance
 * Copyright (C) Tsinghua University
 * TSIGinX@gmail.com
 *
 * This program is free software; you can redistribute it and/or
 * modify it under the terms of the GNU Lesser General Public
 * License as published by the Free Software Foundation; either
 * version 3 of the License, or (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the GNU
 * Lesser General Public License for more details.
 *
 * You should have received a copy of the GNU Lesser General Public License
 * along with this program; if not, write to the Free Software Foundation,
 * Inc., 51 Franklin Street, Fifth Floor, Boston, MA  02110-1301, USA.
 */
package cn.edu.tsinghua.iginx.engine.logical.utils;

import static org.junit.Assert.assertEquals;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import org.junit.Test;

public class OperatorUtilsTest {

  private static List<String> patterns(String... columns) {
    return OperatorUtils.getCteScanPatterns("c", new HashSet<>(Arrays.asList(columns)));
  }

  @Test
  public void testCteScanPatternsKeepOnlyCteColumns() {
    assertEquals(Arrays.asList("c.g", "c.v"), patterns("c.v", "c.g", "other.w"));
    assertEquals(Collections.singletonList("c.g"), patterns("c.g", "other.*"));
    assertEquals(Collections.singletonList("c.x.*"), patterns("c.x.*"));
  }

  @Test
  public void testCteScanPatternsKeepAllColumnsForCoveringWildcard() {
    List<String> all = Collections.singletonList("c.*");
    assertEquals(all, patterns());
    assertEquals(all, patterns("c.g", "*"));
    assertEquals(all, patterns("c.g", "c.*"));
    assertEquals(all, patterns("c.g", "*.v"));
    assertEquals(all, patterns("c.g", "*.*"));
    assertEquals(all, patterns("c.g", "*c.v"));
  }

  @Test
  public void testCteScanPatternsKeepAllColumnsWhenNothingMatches() {
    assertEquals(Collections.singletonList("c.*"), patterns("other.w"));
  }
}
