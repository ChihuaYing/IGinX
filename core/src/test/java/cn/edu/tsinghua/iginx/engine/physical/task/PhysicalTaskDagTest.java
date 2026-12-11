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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import cn.edu.tsinghua.iginx.engine.physical.exception.PhysicalException;
import cn.edu.tsinghua.iginx.engine.physical.memory.execute.SharedResult;
import cn.edu.tsinghua.iginx.engine.physical.memory.execute.Table;
import cn.edu.tsinghua.iginx.engine.physical.task.utils.TaskUtils;
import cn.edu.tsinghua.iginx.engine.shared.RequestContext;
import cn.edu.tsinghua.iginx.engine.shared.data.read.Field;
import cn.edu.tsinghua.iginx.engine.shared.data.read.Header;
import cn.edu.tsinghua.iginx.engine.shared.data.read.Row;
import cn.edu.tsinghua.iginx.engine.shared.data.read.RowStream;
import cn.edu.tsinghua.iginx.engine.shared.expr.ConstantExpression;
import cn.edu.tsinghua.iginx.engine.shared.operator.CteDefinition;
import cn.edu.tsinghua.iginx.engine.shared.operator.CteScan;
import cn.edu.tsinghua.iginx.engine.shared.operator.Project;
import cn.edu.tsinghua.iginx.engine.shared.source.ConstantSource;
import cn.edu.tsinghua.iginx.thrift.DataType;
import cn.edu.tsinghua.iginx.utils.SnowFlakeUtils;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.Test;

public class PhysicalTaskDagTest {

  private static final long TIMEOUT_SECONDS = 10;

  private static final Header HEADER =
      new Header(Collections.singletonList(new Field("t.v", DataType.LONG)));

  private static ExecutorService pool;

  @BeforeClass
  public static void startPool() {
    SnowFlakeUtils.init(0);
    pool = Executors.newCachedThreadPool();
  }

  @AfterClass
  public static void stopPool() {
    pool.shutdownNow();
  }

  /** 与 MemoryPhysicalTaskDispatcher 相同的调度方式，但不依赖元数据和全局线程池 */
  private static void submit(MemoryPhysicalTask task) {
    pool.submit(() -> TaskUtils.executeMemoryTaskChain(task, PhysicalTaskDagTest::submit));
  }

  private static RequestContext newContext() {
    return new RequestContext();
  }

  private static List<Row> rows(long... values) {
    List<Row> rows = new ArrayList<>();
    for (long value : values) {
      rows.add(new Row(HEADER, new Object[] {value}));
    }
    return rows;
  }

  private static UnaryMemoryPhysicalTask newConstantTask(RequestContext context) {
    Project project =
        new Project(
            new ConstantSource(Collections.singletonList(new ConstantExpression(1L, "v"))),
            Collections.singletonList("v"),
            null);
    return new UnaryMemoryPhysicalTask(Collections.singletonList(project), null, context);
  }

  private static TaskExecuteResult awaitResult(PhysicalTask task) throws Exception {
    return CompletableFuture.supplyAsync(task::getResult).get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
  }

  /** 结果固定的内存任务，用来模拟生产者 */
  private static class FixedResultTask extends UnaryMemoryPhysicalTask {

    private final TaskExecuteResult result;

    FixedResultTask(TaskExecuteResult result, RequestContext context) {
      super(Collections.emptyList(), null, context);
      this.result = result;
    }

    @Override
    public TaskExecuteResult execute() {
      return result;
    }
  }

  private static class SharedConsumerTask extends UnaryMemoryPhysicalTask
      implements SharedResultConsumer {

    private final SharedResult sharedResult;

    SharedConsumerTask(SharedResult sharedResult, RequestContext context) {
      super(Collections.emptyList(), sharedResult.getProducer(), context);
      this.sharedResult = sharedResult;
    }

    @Override
    public SharedResult getSharedResult() {
      return sharedResult;
    }

    @Override
    public TaskExecuteResult execute() {
      try {
        return new TaskExecuteResult(sharedResult.acquire());
      } catch (PhysicalException e) {
        return new TaskExecuteResult(e);
      }
    }
  }

  private static SharedConsumerTask addSharedConsumer(
      PhysicalTask producer, SharedResult sharedResult, RequestContext context) {
    SharedConsumerTask consumer = new SharedConsumerTask(sharedResult, context);
    producer.addFollowerTask(consumer);
    return consumer;
  }

  @Test
  public void testMultipleFollowersMustBeSharedResultConsumers() {
    RequestContext context = newContext();
    PhysicalTask producer = new FixedResultTask(new TaskExecuteResult(), context);
    producer.addFollowerTask(
        new UnaryMemoryPhysicalTask(Collections.emptyList(), producer, context));
    assertThrows(
        IllegalStateException.class,
        () ->
            producer.addFollowerTask(new SharedConsumerTask(new SharedResult(producer), context)));
    assertEquals(1, producer.getFollowerTasks().size());

    PhysicalTask sharedProducer = new FixedResultTask(new TaskExecuteResult(), context);
    SharedResult sharedResult = new SharedResult(sharedProducer);
    addSharedConsumer(sharedProducer, sharedResult, context);
    assertThrows(
        IllegalStateException.class,
        () ->
            sharedProducer.addFollowerTask(
                new UnaryMemoryPhysicalTask(Collections.emptyList(), sharedProducer, context)));
    addSharedConsumer(sharedProducer, sharedResult, context);
    assertEquals(2, sharedProducer.getFollowerTasks().size());
    assertThrows(IllegalStateException.class, sharedProducer::getFollowerTask);

    sharedProducer.setFollowerTask(null);
    assertTrue(sharedProducer.getFollowerTasks().isEmpty());
    assertNull(sharedProducer.getFollowerTask());
  }

  @Test
  public void testGetBottomTasksVisitsSharedParentOnce() {
    RequestContext context = newContext();
    StoragePhysicalTask storageTask =
        new StoragePhysicalTask(Collections.emptyList(), null, true, false, context);
    SharedResult sharedResult = new SharedResult(storageTask);
    SharedConsumerTask consumerA = addSharedConsumer(storageTask, sharedResult, context);
    SharedConsumerTask consumerB = addSharedConsumer(storageTask, sharedResult, context);
    BinaryMemoryPhysicalTask root =
        new BinaryMemoryPhysicalTask(Collections.emptyList(), consumerA, consumerB, context);

    List<PhysicalTask> bottomTasks = new ArrayList<>();
    TaskUtils.getBottomTasks(bottomTasks, root);
    assertEquals(1, bottomTasks.size());
    assertSame(storageTask, bottomTasks.get(0));
  }

  @Test
  public void testGetBottomTasksCollectsConstantTask() {
    RequestContext context = newContext();
    UnaryMemoryPhysicalTask constantTask = newConstantTask(context);
    UnaryMemoryPhysicalTask follower =
        new UnaryMemoryPhysicalTask(Collections.emptyList(), constantTask, context);
    constantTask.addFollowerTask(follower);

    List<PhysicalTask> bottomTasks = new ArrayList<>();
    TaskUtils.getBottomTasks(bottomTasks, follower);
    assertEquals(Collections.singletonList(constantTask), bottomTasks);
  }

  @Test
  public void testSharedConstantProducerNotifiesAllConsumers() throws Exception {
    RequestContext context = newContext();
    UnaryMemoryPhysicalTask producer = newConstantTask(context);
    SharedResult sharedResult = new SharedResult(producer);
    SharedConsumerTask consumerA = addSharedConsumer(producer, sharedResult, context);
    SharedConsumerTask consumerB = addSharedConsumer(producer, sharedResult, context);

    List<PhysicalTask> bottomTasks = new ArrayList<>();
    TaskUtils.getBottomTasks(bottomTasks, consumerA);
    assertEquals(Collections.singletonList(producer), bottomTasks);
    submit(producer);

    TaskExecuteResult resultA = awaitResult(consumerA);
    TaskExecuteResult resultB = awaitResult(consumerB);
    assertNull(resultA.getException());
    assertNull(resultB.getException());
    Table tableA = (Table) resultA.getRowStream();
    Table tableB = (Table) resultB.getRowStream();
    assertEquals(1, tableA.getRowSize());
    assertEquals(1L, tableA.getRow(0).getValue(0));
    assertSame(tableA.getRows(), tableB.getRows());
  }

  @Test
  public void testProducerFailureReachesAllConsumers() throws Exception {
    RequestContext context = newContext();
    PhysicalException failure = new PhysicalException("producer failed");
    FixedResultTask producer = new FixedResultTask(new TaskExecuteResult(failure), context);
    SharedResult sharedResult = new SharedResult(producer);
    SharedConsumerTask consumerA = addSharedConsumer(producer, sharedResult, context);
    SharedConsumerTask consumerB = addSharedConsumer(producer, sharedResult, context);

    submit(producer);

    assertSame(failure, awaitResult(consumerA).getException());
    assertSame(failure, awaitResult(consumerB).getException());
  }

  @Test
  public void testSharedResultViewsAreIndependentAndReadOnly() throws PhysicalException {
    RequestContext context = newContext();
    FixedResultTask producer = new FixedResultTask(null, context);
    producer.setResult(new TaskExecuteResult(new Table(HEADER, rows(1, 2, 3))));
    SharedResult sharedResult = new SharedResult(producer);

    Table viewA = sharedResult.acquire();
    Table viewB = sharedResult.acquire();
    assertEquals(1L, viewA.next().getValue(0));
    assertEquals(2L, viewA.next().getValue(0));
    assertEquals(1L, viewB.next().getValue(0));
    assertThrows(UnsupportedOperationException.class, () -> viewA.getRows().add(rows(4).get(0)));
    assertThrows(UnsupportedOperationException.class, () -> viewB.getRows().sort(null));
    assertEquals(3, sharedResult.acquire().getRowSize());
  }

  @Test
  public void testSharedResultMaterializesOnceUnderConcurrentAcquire() throws Exception {
    RequestContext context = newContext();
    AtomicInteger readCount = new AtomicInteger();
    List<Row> source = rows(1, 2, 3);
    RowStream stream =
        new RowStream() {
          private int index = 0;

          @Override
          public Header getHeader() {
            return HEADER;
          }

          @Override
          public void close() {}

          @Override
          public boolean hasNext() {
            return index < source.size();
          }

          @Override
          public Row next() {
            readCount.incrementAndGet();
            return source.get(index++);
          }
        };
    FixedResultTask producer = new FixedResultTask(null, context);
    producer.setResult(new TaskExecuteResult(stream));
    SharedResult sharedResult = new SharedResult(producer);

    ExecutorService acquirePool = Executors.newFixedThreadPool(8);
    try {
      List<Future<Table>> views = new ArrayList<>();
      for (int i = 0; i < 16; i++) {
        views.add(acquirePool.submit(sharedResult::acquire));
      }
      List<Row> sharedRows = null;
      for (Future<Table> view : views) {
        Table table = view.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        assertNotNull(table);
        if (sharedRows == null) {
          sharedRows = table.getRows();
        }
        assertSame(sharedRows, table.getRows());
      }
      assertEquals(Arrays.asList(1L, 2L, 3L), values(sharedRows));
      assertEquals(3, readCount.get());
    } finally {
      acquirePool.shutdownNow();
    }
  }

  @Test
  public void testSharedResultRethrowsMaterializationFailure() {
    RequestContext context = newContext();
    PhysicalException failure = new PhysicalException("read failed");
    RowStream stream =
        new RowStream() {
          @Override
          public Header getHeader() {
            return HEADER;
          }

          @Override
          public void close() {}

          @Override
          public boolean hasNext() {
            return true;
          }

          @Override
          public Row next() throws PhysicalException {
            throw failure;
          }
        };
    FixedResultTask producer = new FixedResultTask(null, context);
    producer.setResult(new TaskExecuteResult(stream));
    SharedResult sharedResult = new SharedResult(producer);

    assertSame(failure, assertThrows(PhysicalException.class, sharedResult::acquire));
    assertSame(failure, assertThrows(PhysicalException.class, sharedResult::acquire));
  }

  @Test
  public void testCteScanTasksProjectSharedResult() throws Exception {
    RequestContext context = newContext();
    Header header =
        new Header(
            Field.KEY,
            Arrays.asList(new Field("c.v", DataType.LONG), new Field("c.w", DataType.LONG)));
    List<Row> rows =
        Arrays.asList(
            new Row(header, 1, new Object[] {10L, 100L}),
            new Row(header, 2, new Object[] {20L, 200L}));
    FixedResultTask producer =
        new FixedResultTask(new TaskExecuteResult(new Table(header, rows)), context);
    SharedResult sharedResult = new SharedResult(producer);
    CteDefinition definition = new CteDefinition(0, "c", null);
    CteScanTask scanW =
        new CteScanTask(
            new CteScan(definition, Collections.singletonList("c.w")), sharedResult, context);
    CteScanTask scanAll = new CteScanTask(new CteScan(definition), sharedResult, context);
    producer.addFollowerTask(scanW);
    producer.addFollowerTask(scanAll);
    BinaryMemoryPhysicalTask root =
        new BinaryMemoryPhysicalTask(Collections.emptyList(), scanW, scanAll, context);
    assertEquals(Collections.singletonList(scanW), TaskUtils.findCteScanTasks(root));

    submit(producer);

    Table tableW = (Table) awaitResult(scanW).getRowStream();
    assertTrue(tableW.getHeader().hasKey());
    assertEquals(1, tableW.getHeader().getFieldSize());
    assertEquals("c.w", tableW.getHeader().getField(0).getName());
    assertEquals(Arrays.asList(100L, 200L), values(tableW.getRows()));
    assertEquals(2L, tableW.getRow(1).getKey());

    Table tableAll = (Table) awaitResult(scanAll).getRowStream();
    assertEquals(2, tableAll.getHeader().getFieldSize());
    assertEquals(Arrays.asList(10L, 20L), values(tableAll.getRows()));
  }

  private static List<Object> values(List<Row> rows) {
    List<Object> values = new ArrayList<>();
    for (Row row : rows) {
      values.add(row.getValue(0));
    }
    return values;
  }
}
