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

import cn.edu.tsinghua.iginx.engine.shared.operator.type.OperatorType;
import cn.edu.tsinghua.iginx.engine.shared.source.GlobalSource;
import cn.edu.tsinghua.iginx.engine.shared.source.Source;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * 读取物化 CTE 结果的叶子算子。生产者子树保存在 {@link CteDefinition} 中而不是 source 里，遍历逻辑树时不会进入生产者。
 *
 * <p>不重写 equals/hashCode：同一棵树中可能有多个引用同一 CTE、列也相同的 CteScan，优化器以算子为 key 建立父子索引，必须按对象身份区分。
 */
public class CteScan extends AbstractUnaryOperator {

  private final CteDefinition definition;

  private final List<String> patterns;

  public CteScan(CteDefinition definition) {
    this(definition, Collections.singletonList(definition.getName() + ".*"));
  }

  public CteScan(CteDefinition definition, List<String> patterns) {
    super(OperatorType.CteScan, new GlobalSource());
    this.definition = Objects.requireNonNull(definition);
    this.patterns = new ArrayList<>(patterns);
  }

  public CteDefinition getDefinition() {
    return definition;
  }

  public List<String> getPatterns() {
    return patterns;
  }

  public void setPatterns(List<String> patterns) {
    this.patterns.clear();
    this.patterns.addAll(patterns);
  }

  @Override
  public Operator copy() {
    return new CteScan(definition, patterns);
  }

  @Override
  public UnaryOperator copyWithSource(Source source) {
    return new CteScan(definition, patterns);
  }

  @Override
  public String getInfo() {
    return "Cte: " + definition.getDisplayName() + ", Patterns: " + String.join(",", patterns);
  }
}
