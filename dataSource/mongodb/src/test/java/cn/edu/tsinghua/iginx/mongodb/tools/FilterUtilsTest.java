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
package cn.edu.tsinghua.iginx.mongodb.tools;

import static org.junit.Assert.*;

import cn.edu.tsinghua.iginx.engine.shared.data.Value;
import cn.edu.tsinghua.iginx.engine.shared.operator.filter.AndFilter;
import cn.edu.tsinghua.iginx.engine.shared.operator.filter.Filter;
import cn.edu.tsinghua.iginx.engine.shared.operator.filter.KeyFilter;
import cn.edu.tsinghua.iginx.engine.shared.operator.filter.NotFilter;
import cn.edu.tsinghua.iginx.engine.shared.operator.filter.Op;
import cn.edu.tsinghua.iginx.engine.shared.operator.filter.OrFilter;
import cn.edu.tsinghua.iginx.engine.shared.operator.filter.ValueFilter;
import com.mongodb.MongoClientSettings;
import com.mongodb.client.model.Filters;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.bson.BsonArray;
import org.bson.BsonDocument;
import org.bson.conversions.Bson;
import org.junit.Test;

public class FilterUtilsTest {

  private static BsonDocument toDocument(Bson bson) {
    return bson.toBsonDocument(BsonDocument.class, MongoClientSettings.getDefaultCodecRegistry());
  }

  private static void assertPreFilter(Bson expected, Filter filter) {
    assertEquals(toDocument(expected), toDocument(FilterUtils.getPreFilter(filter)));
  }

  private static Bson closed(long begin, long end) {
    return Filters.and(Filters.gte("_id", begin), Filters.lte("_id", end));
  }

  @Test
  public void testAllKeys() {
    assertTrue(
        toDocument(FilterUtils.getPreFilter(new ValueFilter("a", Op.E, new Value(1)))).isEmpty());
    assertTrue(
        toDocument(
                FilterUtils.getPreFilter(
                    new OrFilter(
                        Arrays.asList(
                            new KeyFilter(Op.E, 1), new ValueFilter("a", Op.E, new Value(1))))))
            .isEmpty());
  }

  @Test
  public void testNoKeys() {
    Bson none = Filters.exists("_id", false);
    assertPreFilter(none, new KeyFilter(Op.G, Long.MAX_VALUE));
    assertPreFilter(
        none, new AndFilter(Arrays.asList(new KeyFilter(Op.E, 1), new KeyFilter(Op.E, 2))));
  }

  @Test
  public void testEqual() {
    assertPreFilter(Filters.eq("_id", 5L), new KeyFilter(Op.E, 5));
    assertPreFilter(
        Filters.or(Filters.eq("_id", 1L), Filters.eq("_id", 2L)),
        new OrFilter(Arrays.asList(new KeyFilter(Op.E, 2), new KeyFilter(Op.E, 1))));
  }

  @Test
  public void testNotEqual() {
    Bson expected = Filters.or(closed(Long.MIN_VALUE, 2), closed(4, Long.MAX_VALUE));
    assertPreFilter(expected, new KeyFilter(Op.NE, 3));
    assertPreFilter(expected, new NotFilter(new KeyFilter(Op.E, 3)));
  }

  @Test
  public void testNotIn() {
    assertPreFilter(
        Filters.or(closed(Long.MIN_VALUE, 0), Filters.eq("_id", 2L), closed(4, Long.MAX_VALUE)),
        new AndFilter(Arrays.asList(new KeyFilter(Op.NE, 1), new KeyFilter(Op.NE, 3))));

    List<Filter> notEquals = new ArrayList<>();
    for (long key = 0; key < 1000; key++) {
      notEquals.add(new KeyFilter(Op.NE, key * 2));
    }
    BsonArray ranges =
        toDocument(FilterUtils.getPreFilter(new AndFilter(notEquals))).getArray("$or");
    assertEquals(1001, ranges.size());
  }

  @Test
  public void testBoundaries() {
    assertPreFilter(closed(Long.MIN_VALUE, 10), new KeyFilter(Op.LE, 10));
    assertPreFilter(closed(11, Long.MAX_VALUE), new KeyFilter(Op.G, 10));
    assertPreFilter(Filters.eq("_id", Long.MAX_VALUE), new KeyFilter(Op.GE, Long.MAX_VALUE));
  }
}
