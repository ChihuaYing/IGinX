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
package cn.edu.tsinghua.iginx.filesystem.format.parquet;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import cn.edu.tsinghua.iginx.engine.physical.memory.execute.Table;
import cn.edu.tsinghua.iginx.engine.shared.data.Value;
import cn.edu.tsinghua.iginx.engine.shared.operator.filter.AndFilter;
import cn.edu.tsinghua.iginx.engine.shared.operator.filter.Filter;
import cn.edu.tsinghua.iginx.engine.shared.operator.filter.KeyFilter;
import cn.edu.tsinghua.iginx.engine.shared.operator.filter.Op;
import cn.edu.tsinghua.iginx.engine.shared.operator.filter.OrFilter;
import cn.edu.tsinghua.iginx.engine.shared.operator.filter.ValueFilter;
import cn.edu.tsinghua.iginx.filesystem.struct.legacy.parquet.util.Constants;
import cn.edu.tsinghua.iginx.filesystem.test.TableBuilder;
import cn.edu.tsinghua.iginx.thrift.DataType;
import cn.edu.tsinghua.iginx.utils.Pair;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.junit.BeforeClass;
import org.junit.ClassRule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import shaded.iginx.org.apache.parquet.filter2.predicate.FilterApi;
import shaded.iginx.org.apache.parquet.filter2.predicate.FilterPredicate;
import shaded.iginx.org.apache.parquet.filter2.predicate.Operators;

public class FilterUtilsTest {

  @ClassRule public static TemporaryFolder tempFolder = new TemporaryFolder();

  private static Path file;

  @BeforeClass
  public static void createFile() throws IOException {
    TableBuilder builder = new TableBuilder(true, null).names("v").types(DataType.LONG);
    for (long key = 1; key <= 5; key++) {
      builder.key(key, key * 10);
    }
    Table table = builder.build();
    file = tempFolder.getRoot().toPath().resolve("data.parquet");
    ParquetTestUtils.createFile(file, table);
  }

  private static Operators.LongColumn keyColumn() {
    return FilterApi.longColumn(Constants.KEY_FIELD_NAME);
  }

  private static Filter key(Op op, long value) {
    return new KeyFilter(op, value);
  }

  private static Filter or(Filter... children) {
    return new OrFilter(new ArrayList<>(Arrays.asList(children)));
  }

  private static Filter and(Filter... children) {
    return new AndFilter(new ArrayList<>(Arrays.asList(children)));
  }

  private static List<Long> readKeys(Filter filter) throws IOException {
    List<Long> keys = new ArrayList<>();
    try (IParquetReader reader = IParquetReader.builder(file).filter(filter).build()) {
      IRecord record;
      while ((record = reader.read()) != null) {
        for (Map.Entry<Integer, Object> entry : record) {
          if (entry.getKey() == 0) {
            keys.add((Long) entry.getValue());
          }
        }
      }
    }
    return keys;
  }

  @Test
  public void testOrOfKeysBecomesOrPredicate() {
    Pair<FilterPredicate, Boolean> result =
        FilterUtils.toFilterPredicate(or(key(Op.E, 1), key(Op.E, 2)));
    FilterPredicate expected =
        FilterApi.or(FilterApi.eq(keyColumn(), 1L), FilterApi.eq(keyColumn(), 2L));
    assertEquals(expected, result.k);
  }

  @Test
  public void testNestedAndOr() {
    Pair<FilterPredicate, Boolean> result =
        FilterUtils.toFilterPredicate(and(key(Op.GE, 0), or(key(Op.E, 1), key(Op.E, 3))));
    FilterPredicate expected =
        FilterApi.and(
            FilterApi.gtEq(keyColumn(), 0L),
            FilterApi.or(FilterApi.eq(keyColumn(), 1L), FilterApi.eq(keyColumn(), 3L)));
    assertEquals(expected, result.k);
  }

  @Test
  public void testOrWithValueFilterIsNotPushedDown() {
    Pair<FilterPredicate, Boolean> result =
        FilterUtils.toFilterPredicate(or(key(Op.E, 1), new ValueFilter("v", Op.E, new Value(20L))));
    assertNull(result.k);
    assertTrue(result.v);
  }

  @Test
  public void testReadWithSingleRange() throws IOException {
    assertEquals(Arrays.asList(1L), readKeys(key(Op.E, 1)));
    assertEquals(Arrays.asList(2L, 3L), readKeys(and(key(Op.GE, 2), key(Op.LE, 3))));
  }

  @Test
  public void testReadWithMultipleRanges() throws IOException {
    assertEquals(Arrays.asList(1L, 2L), readKeys(or(key(Op.E, 1), key(Op.E, 2))));
    assertEquals(Arrays.asList(1L, 5L), readKeys(or(key(Op.L, 2), key(Op.G, 4))));
    assertEquals(
        Arrays.asList(1L, 3L), readKeys(and(key(Op.GE, 0), or(key(Op.E, 1), key(Op.E, 3)))));
  }

  @Test
  public void testReadWithNotEqual() throws IOException {
    // ParquetReadWriter.scanData 把 KEY != 3 的区间集合转成 OrFilter，再与原条件 AND
    Filter notEqual = and(or(key(Op.L, 3), key(Op.G, 3)), key(Op.NE, 3));
    assertEquals(Arrays.asList(1L, 2L, 4L, 5L), readKeys(notEqual));
  }
}
