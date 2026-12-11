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
package cn.edu.tsinghua.iginx.sql.statement.select;

import cn.edu.tsinghua.iginx.engine.shared.expr.Expression;
import cn.edu.tsinghua.iginx.engine.shared.operator.CteDefinition;
import cn.edu.tsinghua.iginx.engine.shared.operator.Operator;
import cn.edu.tsinghua.iginx.sql.SQLConstant;
import cn.edu.tsinghua.iginx.utils.Pair;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class CommonTableExpression {

  private final String name;

  private final List<String> columns;

  private final SelectStatement statement;

  private Operator root;

  // 主查询中引用本 CTE 的次数
  private int mainQueryReferences = 0;

  // 其他 CTE 定义中引用本 CTE 的次数，key 为引用方 CTE
  private final Map<CommonTableExpression, Integer> cteReferences = new LinkedHashMap<>();

  // 非空表示本 CTE 被物化，引用处生成 CteScan
  private CteDefinition definition;

  public CommonTableExpression(SelectStatement statement, String name) {
    this(statement, name, Collections.emptyList());
  }

  public CommonTableExpression(SelectStatement statement, String name, List<String> columns) {
    this.name = name;
    this.columns = columns;
    this.statement = statement;
  }

  public String getName() {
    return name;
  }

  public List<String> getColumns() {
    return columns;
  }

  public SelectStatement getStatement() {
    return statement;
  }

  public Operator getRoot() {
    return root;
  }

  public void setRoot(Operator root) {
    this.root = root;
  }

  /**
   * 记录一次对本 CTE 的引用
   *
   * @param owner 引用所在的 CTE，为 null 表示引用位于主查询
   */
  public void addReference(CommonTableExpression owner) {
    if (owner == null) {
      mainQueryReferences++;
    } else {
      cteReferences.merge(owner, 1, Integer::sum);
    }
  }

  public int getMainQueryReferences() {
    return mainQueryReferences;
  }

  public Map<CommonTableExpression, Integer> getCteReferences() {
    return Collections.unmodifiableMap(cteReferences);
  }

  public CteDefinition getDefinition() {
    return definition;
  }

  public void setDefinition(CteDefinition definition) {
    this.definition = definition;
  }

  public List<Pair<String, String>> getAliasList() {
    if (columns.isEmpty()) {
      return statement.getSubQueryAliasList(name);
    } else {
      List<Pair<String, String>> aliasList = new ArrayList<>(columns.size());
      for (int i = 0; i < columns.size(); i++) {
        Expression expression = statement.getExpressions().get(i);
        String originName =
            expression.hasAlias() ? expression.getAlias() : expression.getColumnName();
        aliasList.add(new Pair<>(originName, name + SQLConstant.DOT + columns.get(i)));
      }
      return aliasList;
    }
  }
}
