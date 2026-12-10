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
package cn.edu.tsinghua.iginx.engine.physical.memory.execute.stream;

import cn.edu.tsinghua.iginx.engine.physical.exception.PhysicalException;
import cn.edu.tsinghua.iginx.engine.physical.memory.execute.utils.HeaderUtils;
import cn.edu.tsinghua.iginx.engine.physical.memory.execute.utils.RowUtils;
import cn.edu.tsinghua.iginx.engine.shared.data.read.Header;
import cn.edu.tsinghua.iginx.engine.shared.data.read.Row;
import cn.edu.tsinghua.iginx.engine.shared.data.read.RowStream;
import cn.edu.tsinghua.iginx.engine.shared.operator.type.OuterJoinType;
import java.util.Collections;
import java.util.List;
import java.util.function.Function;

/** 连接条件不可能成立（见 HeaderUtils.isJoinConditionUnsatisfiable）时的连接结果：所有行都按未匹配输出。 */
public class NoMatchJoinLazyStream extends BinaryLazyStream {

  private final Header header;

  /** 为 null 表示不输出该侧的行 */
  private final Function<Row, Row> mapperA;

  private final Function<Row, Row> mapperB;

  private NoMatchJoinLazyStream(
      RowStream streamA,
      RowStream streamB,
      Header header,
      Function<Row, Row> mapperA,
      Function<Row, Row> mapperB) {
    super(streamA, streamB);
    this.header = header;
    this.mapperA = mapperA;
    this.mapperB = mapperB;
  }

  /** 内连接（outerType 为 null）或外连接。 */
  public static NoMatchJoinLazyStream of(
      RowStream streamA,
      RowStream streamB,
      String prefixA,
      String prefixB,
      OuterJoinType outerType,
      List<String> extraJoinPaths)
      throws PhysicalException {
    Header headerA = streamA.getHeader();
    Header headerB = streamB.getHeader();
    boolean cutRight = outerType != OuterJoinType.RIGHT;
    // 缺失一侧没有连接列，不存在需要合并的同名列，两侧的列都原样保留
    Header header =
        HeaderUtils.constructNewHead(
            headerA, headerB, prefixA, prefixB, cutRight, Collections.emptyList(), extraJoinPaths);
    Function<Row, Row> mapperA = null;
    Function<Row, Row> mapperB = null;
    if (outerType == OuterJoinType.LEFT || outerType == OuterJoinType.FULL) {
      int size = HeaderUtils.anotherRowSize(header, headerA, prefixA);
      mapperA = row -> RowUtils.constructUnmatchedRow(header, row, prefixA, size, true);
    }
    if (outerType == OuterJoinType.RIGHT || outerType == OuterJoinType.FULL) {
      int size = HeaderUtils.anotherRowSize(header, headerB, prefixB);
      mapperB = row -> RowUtils.constructUnmatchedRow(header, row, prefixB, size, false);
    }
    return new NoMatchJoinLazyStream(streamA, streamB, header, mapperA, mapperB);
  }

  public static NoMatchJoinLazyStream ofSingleJoin(
      RowStream streamA, RowStream streamB, List<String> extraJoinPaths) throws PhysicalException {
    Header header =
        HeaderUtils.constructNewHead(
            streamA.getHeader(), streamB.getHeader(), true, extraJoinPaths);
    return new NoMatchJoinLazyStream(
        streamA,
        streamB,
        header,
        row -> RowUtils.constructUnmatchedSingleJoinRow(header, row),
        null);
  }

  public static NoMatchJoinLazyStream ofMarkJoin(
      RowStream streamA, RowStream streamB, String markColumn, boolean isAntiJoin)
      throws PhysicalException {
    Header header = HeaderUtils.constructNewHead(streamA.getHeader(), markColumn);
    return new NoMatchJoinLazyStream(
        streamA,
        streamB,
        header,
        row -> RowUtils.constructNewRowWithMark(header, row, isAntiJoin),
        null);
  }

  @Override
  public Header getHeader() {
    return header;
  }

  @Override
  public boolean hasNext() throws PhysicalException {
    return (mapperA != null && streamA.hasNext()) || (mapperB != null && streamB.hasNext());
  }

  @Override
  public Row next() throws PhysicalException {
    if (mapperA != null && streamA.hasNext()) {
      return mapperA.apply(streamA.next());
    }
    if (mapperB != null && streamB.hasNext()) {
      return mapperB.apply(streamB.next());
    }
    throw new IllegalStateException("row stream doesn't have more data!");
  }
}
