package com.faire.yawn.query

import org.hibernate.Criteria
import org.hibernate.criterion.CriteriaQuery

internal class DistinctOrderSelection(
    val propertyPaths: Set<String>,
    val projectionAliases: Set<String>,
) {
    fun columns(criteria: Criteria, query: CriteriaQuery): Set<String> = buildSet {
        for (path in propertyPaths) {
            addAll(query.getColumns(path, criteria))
        }
        for (alias in projectionAliases) {
            addAll(query.getColumnsUsingProjection(criteria, alias))
        }
    }
}
