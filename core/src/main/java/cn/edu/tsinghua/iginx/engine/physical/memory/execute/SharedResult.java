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
package cn.edu.tsinghua.iginx.engine.physical.memory.execute;

import cn.edu.tsinghua.iginx.engine.physical.exception.PhysicalException;
import cn.edu.tsinghua.iginx.engine.physical.task.PhysicalTask;
import cn.edu.tsinghua.iginx.engine.physical.task.TaskExecuteResult;
import cn.edu.tsinghua.iginx.engine.shared.data.read.Header;
import cn.edu.tsinghua.iginx.engine.shared.data.read.Row;
import cn.edu.tsinghua.iginx.engine.shared.data.read.RowStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * 一个任务的结果被多个下游共享时使用。第一次 {@link #acquire()} 时读取并物化生产者的结果，之后每次调用返回一个游标独立的只读视图；
 * 生产者失败或物化失败时，每次调用都抛出同一个异常。
 *
 * <p>结果在查询结束前一直持有，不提前释放。
 */
public class SharedResult {

  private final PhysicalTask producer;

  private boolean materialized = false;

  private Header header;

  private List<Row> rows;

  private PhysicalException failure;

  public SharedResult(PhysicalTask producer) {
    this.producer = Objects.requireNonNull(producer, "producer task should not be null");
  }

  public PhysicalTask getProducer() {
    return producer;
  }

  public synchronized Table acquire() throws PhysicalException {
    if (!materialized) {
      materialize();
      materialized = true;
    }
    if (failure != null) {
      throw failure;
    }
    return new Table(header, rows);
  }

  private void materialize() {
    TaskExecuteResult result = producer.getResult();
    if (result == null) {
      failure = new PhysicalException("unexpected producer task execute result: null");
      return;
    }
    if (result.getException() != null) {
      failure = result.getException();
      return;
    }
    RowStream stream = result.getRowStream();
    if (stream == null) {
      failure = new PhysicalException("row stream of producer task has already been consumed");
      return;
    }
    try {
      header = stream.getHeader();
      List<Row> materializedRows;
      if (stream instanceof Table) {
        materializedRows = ((Table) stream).getRows();
      } else {
        materializedRows = new ArrayList<>();
        while (stream.hasNext()) {
          materializedRows.add(stream.next());
        }
      }
      rows = Collections.unmodifiableList(materializedRows);
    } catch (PhysicalException e) {
      failure = e;
    } catch (RuntimeException e) {
      failure = new PhysicalException(e);
    } finally {
      try {
        stream.close();
      } catch (PhysicalException e) {
        if (failure == null) {
          failure = e;
        }
      }
    }
    if (failure != null) {
      header = null;
      rows = null;
    }
  }
}
