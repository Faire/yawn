package com.faire.yawn.query

import org.hibernate.Criteria
import org.hibernate.criterion.CriteriaQuery
import org.hibernate.criterion.Order

internal class DistinctPropertyOrder(
    path: String,
    ascending: Boolean,
    private val selection: DistinctOrderSelection,
    private val onViolation: () -> Unit,
) : Order(path, ascending) {
    override fun toSqlString(criteria: Criteria, criteriaQuery: CriteriaQuery): String {
        val selected = selection.columns(criteria, criteriaQuery)
        if (!criteriaQuery.getColumnsUsingProjection(criteria, propertyName).all { it in selected }) {
            onViolation()
        }
        return super.toSqlString(criteria, criteriaQuery)
    }
}
