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
package cn.edu.tsinghua.iginx.engine.shared.operator;

/**
 * 物化 CTE 的定义，持有生产者子树。
 *
 * <p>同一个 CTE 的所有 {@link CteScan} 共享同一个定义对象，物理层以对象身份识别同一个 CTE，因此不重写 equals/hashCode。
 */
public class CteDefinition {

  private final int id;

  private final String name;

  private Operator root;

  public CteDefinition(int id, String name, Operator root) {
    this.id = id;
    this.name = name;
    this.root = root;
  }

  public int getId() {
    return id;
  }

  public String getName() {
    return name;
  }

  public Operator getRoot() {
    return root;
  }

  public void setRoot(Operator root) {
    this.root = root;
  }

  public String getDisplayName() {
    return name + "#" + id;
  }
}
