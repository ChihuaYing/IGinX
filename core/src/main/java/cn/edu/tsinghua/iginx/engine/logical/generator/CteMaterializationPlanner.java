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
package cn.edu.tsinghua.iginx.engine.logical.generator;

import cn.edu.tsinghua.iginx.sql.statement.select.CommonTableExpression;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 决定哪些 CTE 需要物化。
 *
 * <p>CTE 的有效引用次数 eff(c) = Σ n(owner, c) × w(owner)：owner 为主查询或物化的 CTE 时 w = 1，owner 为内联的 CTE 时 w =
 * eff(owner)。eff(c) >= 2 时物化。CTE 只能引用在它之前声明的 CTE，所以按声明顺序倒序计算即可。
 */
public class CteMaterializationPlanner {

  private CteMaterializationPlanner() {}

  public static Set<CommonTableExpression> plan(List<CommonTableExpression> cteList) {
    Map<CommonTableExpression, Integer> effectiveReferences = new IdentityHashMap<>();
    Set<CommonTableExpression> materialized = Collections.newSetFromMap(new IdentityHashMap<>());
    for (int i = cteList.size() - 1; i >= 0; i--) {
      CommonTableExpression cte = cteList.get(i);
      int eff = cte.getMainQueryReferences();
      for (Map.Entry<CommonTableExpression, Integer> entry : cte.getCteReferences().entrySet()) {
        CommonTableExpression owner = entry.getKey();
        int weight = materialized.contains(owner) ? 1 : effectiveReferences.getOrDefault(owner, 0);
        eff += entry.getValue() * weight;
      }
      effectiveReferences.put(cte, eff);
      if (eff >= 2) {
        materialized.add(cte);
      }
    }
    return materialized;
  }
}
