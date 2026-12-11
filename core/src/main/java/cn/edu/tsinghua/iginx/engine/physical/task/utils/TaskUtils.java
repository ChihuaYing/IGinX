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
package cn.edu.tsinghua.iginx.engine.physical.task.utils;

import cn.edu.tsinghua.iginx.engine.physical.exception.PhysicalException;
import cn.edu.tsinghua.iginx.engine.physical.task.BinaryMemoryPhysicalTask;
import cn.edu.tsinghua.iginx.engine.physical.task.CteScanTask;
import cn.edu.tsinghua.iginx.engine.physical.task.MemoryPhysicalTask;
import cn.edu.tsinghua.iginx.engine.physical.task.MultipleMemoryPhysicalTask;
import cn.edu.tsinghua.iginx.engine.physical.task.PhysicalTask;
import cn.edu.tsinghua.iginx.engine.physical.task.TaskExecuteResult;
import cn.edu.tsinghua.iginx.engine.physical.task.UnaryMemoryPhysicalTask;
import cn.edu.tsinghua.iginx.engine.shared.operator.CteDefinition;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class TaskUtils {

  private static final Logger LOGGER = LoggerFactory.getLogger(TaskUtils.class);

  /** 收集需要提交执行的底层任务：存储任务、全局任务，以及从常量开始的内存任务。物理计划可能是 DAG，每个任务只收集一次。 */
  public static void getBottomTasks(List<PhysicalTask> tasks, PhysicalTask root) {
    getBottomTasks(tasks, root, Collections.newSetFromMap(new IdentityHashMap<>()));
  }

  private static void getBottomTasks(
      List<PhysicalTask> tasks, PhysicalTask root, Set<PhysicalTask> visited) {
    if (root == null || !visited.add(root)) {
      return;
    }
    switch (root.getType()) {
      case Storage:
      case Global:
        tasks.add(root);
        break;
      case BinaryMemory:
        BinaryMemoryPhysicalTask binaryMemoryPhysicalTask = (BinaryMemoryPhysicalTask) root;
        getBottomTasks(tasks, binaryMemoryPhysicalTask.getParentTaskA(), visited);
        getBottomTasks(tasks, binaryMemoryPhysicalTask.getParentTaskB(), visited);
        break;
      case UnaryMemory:
        UnaryMemoryPhysicalTask unaryMemoryPhysicalTask = (UnaryMemoryPhysicalTask) root;
        if (unaryMemoryPhysicalTask.isProjectFromConstant()) {
          tasks.add(root);
        } else {
          getBottomTasks(tasks, unaryMemoryPhysicalTask.getParentTask(), visited);
        }
        break;
      case MultipleMemory:
        MultipleMemoryPhysicalTask multipleMemoryPhysicalTask = (MultipleMemoryPhysicalTask) root;
        for (PhysicalTask parentTask : multipleMemoryPhysicalTask.getParentTasks()) {
          getBottomTasks(tasks, parentTask, visited);
        }
        break;
      default:
        throw new RuntimeException("unknown task type: " + root.getType());
    }
  }

  /** 收集 root 直接或间接引用的物化 CTE，每个 CTE 返回一个 CteScanTask，按 CTE 声明顺序排列。 */
  public static List<CteScanTask> findCteScanTasks(PhysicalTask root) {
    Map<CteDefinition, CteScanTask> cteScanTasks = new IdentityHashMap<>();
    findCteScanTasks(root, cteScanTasks, Collections.newSetFromMap(new IdentityHashMap<>()));
    List<CteScanTask> result = new ArrayList<>(cteScanTasks.values());
    result.sort(Comparator.comparingInt(task -> task.getCteScan().getDefinition().getId()));
    return result;
  }

  private static void findCteScanTasks(
      PhysicalTask root, Map<CteDefinition, CteScanTask> cteScanTasks, Set<PhysicalTask> visited) {
    if (root == null || !visited.add(root)) {
      return;
    }
    if (root instanceof CteScanTask) {
      cteScanTasks.putIfAbsent(
          ((CteScanTask) root).getCteScan().getDefinition(), (CteScanTask) root);
    }
    switch (root.getType()) {
      case BinaryMemory:
        BinaryMemoryPhysicalTask binaryMemoryPhysicalTask = (BinaryMemoryPhysicalTask) root;
        findCteScanTasks(binaryMemoryPhysicalTask.getParentTaskA(), cteScanTasks, visited);
        findCteScanTasks(binaryMemoryPhysicalTask.getParentTaskB(), cteScanTasks, visited);
        break;
      case UnaryMemory:
        findCteScanTasks(((UnaryMemoryPhysicalTask) root).getParentTask(), cteScanTasks, visited);
        break;
      case MultipleMemory:
        for (PhysicalTask parentTask : ((MultipleMemoryPhysicalTask) root).getParentTasks()) {
          findCteScanTasks(parentTask, cteScanTasks, visited);
        }
        break;
      default:
        break;
    }
  }

  /** 通知 task 的所有下游它已完成，返回因此可以开始执行的下游。 */
  public static List<MemoryPhysicalTask> notifyFollowerTasks(PhysicalTask task) {
    List<MemoryPhysicalTask> readyTasks = new ArrayList<>();
    for (PhysicalTask followerTask : task.getFollowerTasks()) {
      MemoryPhysicalTask memoryTask = (MemoryPhysicalTask) followerTask;
      if (memoryTask.notifyParentReady()) {
        readyTasks.add(memoryTask);
      }
    }
    return readyTasks;
  }

  /** 执行 task，之后沿下游链式执行：第一个可以执行的下游在当前线程继续执行，其余的交给 submitter 放回队列。 */
  public static void executeMemoryTaskChain(
      MemoryPhysicalTask task, Consumer<MemoryPhysicalTask> submitter) {
    MemoryPhysicalTask currentTask = task;
    while (currentTask != null) {
      TaskExecuteResult result;
      long startTime = System.currentTimeMillis();
      try {
        result = currentTask.execute();
      } catch (Exception e) {
        LOGGER.error("execute memory task failure: ", e);
        result = new TaskExecuteResult(new PhysicalException(e));
      }
      long span = System.currentTimeMillis() - startTime;
      currentTask.setSpan(span);
      currentTask.setResult(result);
      List<MemoryPhysicalTask> readyTasks = notifyFollowerTasks(currentTask);
      currentTask = null;
      for (MemoryPhysicalTask readyTask : readyTasks) {
        if (currentTask == null) {
          currentTask = readyTask;
        } else {
          submitter.accept(readyTask);
        }
      }
    }
  }
}
