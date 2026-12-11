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
package cn.edu.tsinghua.iginx.engine.physical.task;

import cn.edu.tsinghua.iginx.engine.physical.exception.PhysicalException;
import cn.edu.tsinghua.iginx.engine.physical.memory.execute.SharedResult;
import cn.edu.tsinghua.iginx.engine.physical.memory.execute.Table;
import cn.edu.tsinghua.iginx.engine.physical.task.visitor.TaskVisitor;
import cn.edu.tsinghua.iginx.engine.shared.RequestContext;
import cn.edu.tsinghua.iginx.engine.shared.data.read.Field;
import cn.edu.tsinghua.iginx.engine.shared.data.read.Header;
import cn.edu.tsinghua.iginx.engine.shared.data.read.Row;
import cn.edu.tsinghua.iginx.engine.shared.operator.CteScan;
import cn.edu.tsinghua.iginx.utils.StringUtils;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/** 读取物化 CTE 的共享结果，并只保留本次引用需要的列 */
public class CteScanTask extends UnaryMemoryPhysicalTask implements SharedResultConsumer {

  private final CteScan cteScan;

  private final SharedResult sharedResult;

  public CteScanTask(CteScan cteScan, SharedResult sharedResult, RequestContext context) {
    super(Collections.singletonList(cteScan), sharedResult.getProducer(), context);
    this.cteScan = cteScan;
    this.sharedResult = sharedResult;
  }

  public CteScan getCteScan() {
    return cteScan;
  }

  @Override
  public SharedResult getSharedResult() {
    return sharedResult;
  }

  @Override
  public TaskExecuteResult execute() {
    try {
      return new TaskExecuteResult(project(sharedResult.acquire()));
    } catch (PhysicalException e) {
      return new TaskExecuteResult(e);
    }
  }

  private Table project(Table table) {
    Header header = table.getHeader();
    List<Predicate<String>> matchers =
        cteScan.getPatterns().stream()
            .map(StringUtils::toColumnMatcher)
            .collect(Collectors.toList());
    List<Field> fields = new ArrayList<>();
    List<Integer> indexes = new ArrayList<>();
    for (int i = 0; i < header.getFieldSize(); i++) {
      Field field = header.getField(i);
      if (matchers.stream().anyMatch(matcher -> matcher.test(field.getName()))) {
        fields.add(field);
        indexes.add(i);
      }
    }
    if (fields.size() == header.getFieldSize()) {
      return table;
    }

    Header projectedHeader = new Header(header.getKey(), fields);
    List<Row> rows = new ArrayList<>(table.getRowSize());
    for (Row row : table.getRows()) {
      Object[] values = new Object[indexes.size()];
      for (int i = 0; i < indexes.size(); i++) {
        values[i] = row.getValue(indexes.get(i));
      }
      rows.add(new Row(projectedHeader, row.getKey(), values));
    }
    return new Table(projectedHeader, rows);
  }

  /** 生产者可能被多个 CteScanTask 共享，由 EXPLAIN 单独展示，这里不再进入生产者 */
  @Override
  public void accept(TaskVisitor visitor) {
    visitor.enter();
    visitor.visit(this);
    visitor.leave();
  }
}
