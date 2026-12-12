package com.faire.yawn.query

import com.faire.yawn.project.CriteriaSqlScope
import com.faire.yawn.project.YawnSqlScope
import com.faire.yawn.query.YawnQueryOrder.Direction
import org.hibernate.Criteria
import org.hibernate.NullPrecedence
import org.hibernate.criterion.CriteriaQuery
import org.hibernate.criterion.Order

/**
 * Hibernate [Order] for a [YawnQueryOrder] whose target is a raw SQL expression.
 *
 * An [Order] can only be built for a property name, so ordering by an expression means overriding how it renders.
 * The expression is assembled there rather than up front because rendering is the only place the ORM will resolve
 * an entity property to the physical column backing it, which is what [YawnSqlScope.sql] is built on.
 */
internal class SqlExpressionOrder<SOURCE : Any>(
    private val context: YawnCompilationContext,
    private val expression: YawnSqlScope<SOURCE>.() -> String,
    private val direction: Direction,
    private val nullPrecedence: NullPrecedence,
    private val pathValidation: PathValidation? = null,
) : Order(SQL_EXPRESSION_PROPERTY_NAME, direction == Direction.ASC) {
    class PathValidation(
        val isSelected: (String) -> Boolean,
        val onViolation: () -> Unit,
    )

    override fun toSqlString(
        criteria: Criteria,
        criteriaQuery: CriteriaQuery,
    ): String {
        var unselectedPath = false
        fun checkPath(path: String) {
            if (pathValidation?.isSelected?.invoke(path) == false) {
                unselectedPath = true
            }
        }
        val onPath = if (pathValidation == null) null else ::checkPath
        val scope = CriteriaSqlScope<SOURCE>(context, criteria, criteriaQuery, onPath)
        val sql = expression(scope)
        if (unselectedPath) pathValidation?.onViolation?.invoke()
        return criteriaQuery.factory.jdbcServices.dialect.renderOrderByElement(
            sql,
            null,
            directionSql,
            nullPrecedence,
        )
    }

    /** The expression cannot be rendered outside of a query, so this only identifies the order in logs. */
    override fun toString(): String = "$SQL_EXPRESSION_PROPERTY_NAME $directionSql"

    private val directionSql: String
        get() = when (direction) {
            Direction.ASC -> "asc"
            Direction.DESC -> "desc"
        }
}

/** Stands in for the property name an [Order] requires; it is never resolved, since rendering is overridden. */
private const val SQL_EXPRESSION_PROPERTY_NAME = "<sql expression>"
