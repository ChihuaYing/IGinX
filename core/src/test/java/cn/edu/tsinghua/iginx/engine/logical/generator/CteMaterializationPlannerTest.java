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
package cn.edu.tsinghua.iginx.engine.logical.generator;

import static org.junit.Assert.assertEquals;

import cn.edu.tsinghua.iginx.sql.TestUtils;
import cn.edu.tsinghua.iginx.sql.statement.select.CommonTableExpression;
import cn.edu.tsinghua.iginx.sql.statement.select.SelectStatement;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.Test;

public class CteMaterializationPlannerTest {

  private static List<CommonTableExpression> parseCteList(String sql) {
    return ((SelectStatement) TestUtils.buildStatement(sql)).getCteList();
  }

  private static Set<String> plan(String sql) {
    return CteMaterializationPlanner.plan(parseCteList(sql)).stream()
        .map(CommonTableExpression::getName)
        .collect(Collectors.toSet());
  }

  @Test
  public void testSingleReferenceIsInlined() {
    assertEquals(
        Collections.emptySet(), plan("WITH a AS (SELECT v FROM t) SELECT v FROM a WHERE v > 1;"));
  }

  @Test
  public void testSelfJoinIsMaterialized() {
    assertEquals(
        Collections.singleton("a"),
        plan("WITH a AS (SELECT v FROM t) SELECT * FROM a AS x JOIN a AS y ON x.v = y.v;"));
  }

  @Test
  public void testReferencesInSubQueriesAreCounted() {
    String sql = "WITH a AS (SELECT v FROM t) SELECT v FROM a WHERE v IN (SELECT v FROM a);";
    List<CommonTableExpression> cteList = parseCteList(sql);
    assertEquals(2, cteList.get(0).getMainQueryReferences());
    assertEquals(Collections.singleton("a"), plan(sql));
  }

  @Test
  public void testReferenceFromMaterializedCteCountsOnce() {
    // b 被物化，a 只在 b 中被引用一次，计算一次 b 只需要计算一次 a
    assertEquals(
        Collections.singleton("b"),
        plan(
            "WITH a AS (SELECT v FROM t), b AS (SELECT v FROM a) "
                + "SELECT * FROM b AS x JOIN b AS y ON x.v = y.v;"));
  }

  @Test
  public void testReferencesFromInlinedCteAreMultiplied() {
    // b 只被引用一次而内联，b 中对 a 的两次引用都会展开到主查询中
    String sql =
        "WITH a AS (SELECT v FROM t), b AS (SELECT * FROM a AS p JOIN a AS q ON p.v = q.v) "
            + "SELECT * FROM b;";
    List<CommonTableExpression> cteList = parseCteList(sql);
    assertEquals(0, cteList.get(0).getMainQueryReferences());
    assertEquals(Integer.valueOf(2), cteList.get(0).getCteReferences().get(cteList.get(1)));
    assertEquals(Collections.singleton("a"), plan(sql));
  }

  @Test
  public void testUnusedCteContributesNothing() {
    assertEquals(
        Collections.emptySet(),
        plan(
            "WITH a AS (SELECT v FROM t), b AS (SELECT * FROM a AS p JOIN a AS q ON p.v = q.v) "
                + "SELECT v FROM t;"));
  }

  @Test
  public void testNestedMaterialization() {
    // c 被引用两次；b 在 c 中被引用两次；a 在 b 中被引用一次
    assertEquals(
        new HashSet<>(Arrays.asList("b", "c")),
        plan(
            "WITH a AS (SELECT v FROM t), b AS (SELECT v FROM a), "
                + "c AS (SELECT * FROM b AS p JOIN b AS q ON p.v = q.v) "
                + "SELECT * FROM c AS x JOIN c AS y ON x.p.v = y.p.v;"));
  }
}
