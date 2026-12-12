package com.faire.yawn.query

import com.faire.yawn.YawnTableDef
import com.faire.yawn.YawnTableDefParent.AssociationTableDefParent
import com.faire.yawn.criteria.query.JoinYawnQueryScope
import com.faire.yawn.project.AliasedYawnValueProjector
import com.faire.yawn.project.ResolvedProjectionAdapter
import com.faire.yawn.project.YawnQueryProjection
import com.faire.yawn.query.YawnDistinctOrderValidation.Reason
import com.faire.yawn.query.YawnDistinctOrderValidation.Rule
import com.faire.yawn.query.YawnDistinctOrderValidation.Violation
import com.faire.yawn.query.YawnQueryRestriction.YawnQueryRestrictionWithNestedRestriction
import org.hibernate.criterion.Order
import org.hibernate.criterion.Projection
import org.hibernate.criterion.Projections
import org.hibernate.sql.JoinType

/**
 * The mutable building block used by Yawn to allow users to build queries piece-meal.
 * It can be compiled into a [CompiledYawnQuery] using a [YawnQueryFactory].
 */
data class YawnQuery<SOURCE : Any, T : Any>(
    val clazz: Class<T>,
    val criteria: MutableList<YawnQueryCriterion<SOURCE>> = mutableListOf(),
    val joins: MutableList<YawnQueryJoin<SOURCE>> = mutableListOf(),
    val orders: MutableList<YawnQueryOrder<SOURCE>> = mutableListOf(),
    val queryHints: MutableList<YawnQueryHint<SOURCE>> = mutableListOf(),
    var projection: YawnQueryProjection<SOURCE, *>? = null,

    var offset: Int? = null,
    var maxResults: Int? = null,
    var lockMode: YawnLockMode? = null,
    var distinct: Boolean = false,
) : YawnQueryWithCriterion<SOURCE, T> {

    override fun addCriterion(criterion: YawnQueryCriterion<SOURCE>) {
        criteria.add(criterion)
    }

    internal fun <D : YawnTableDef<SOURCE, F>, F : Any> registerJoin(
        column: YawnTableDef<SOURCE, *>.JoinColumnDef<F, D>,
        joinType: JoinType,
        lambda: JoinYawnQueryScope<SOURCE, F, D>.(tableDef: D) -> Unit = {},
    ): YawnQueryJoin<SOURCE> {
        val parent = AssociationTableDefParent(column)
        val join = YawnQueryJoin<SOURCE>(
            columnDef = column,
            parent = parent,
            joinType = joinType,
        )
        join.joinCriteria.addAll(
            createJoinCriteria(column, join, lambda),
        )

        joins.add(join)
        return join
    }

    private fun <F : Any, D : YawnTableDef<SOURCE, F>> createJoinCriteria(
        column: YawnTableDef<SOURCE, *>.JoinColumnDef<F, D>,
        join: YawnQueryJoin<SOURCE>,
        lambda: JoinYawnQueryScope<SOURCE, F, D>.(tableDef: D) -> Unit,
    ): List<YawnQueryCriterion<SOURCE>> {
        val def = column.joinTableDef(join.parent)

        val criteria = mutableListOf<YawnQueryCriterion<SOURCE>>()
        val subQuery = object : YawnQueryWithCriterion<SOURCE, F> {
            override fun addCriterion(criterion: YawnQueryCriterion<SOURCE>) {
                criteria.add(criterion)
            }
        }

        JoinYawnQueryScope.applyLambda(subQuery, def, lambda)

        return criteria
    }

    fun clone(): YawnQuery<SOURCE, T> {
        return copy(
            criteria = MutableList(criteria.size) { criteria[it].copy() },
            joins = MutableList(joins.size) { joins[it].copy() },
            orders = MutableList(orders.size) { orders[it].copy() },
            queryHints = MutableList(queryHints.size) { queryHints[it] },
        )
    }

    /**
     * Query factories should use this to compile the orders so opted-in validation sees the full query.
     */
    fun compileOrders(context: YawnCompilationContext): List<Order> {
        val validation = context.distinctOrderValidation
        val resolved = projection as? ResolvedProjectionAdapter<SOURCE, *>
        if (validation == null || !distinct || orders.isEmpty() || resolved == null) {
            return orders.map { it.compile(context) }
        }

        val selection = resolved.selectedOrderColumns(context)
        return orders.mapIndexed { index, order ->
            fun report(reason: Reason) {
                validation.onViolation(Violation(clazz, index + 1, reason))
            }

            when (val target = order.target) {
                is YawnQueryOrder.Target.Property -> {
                    val path = target.property.generatePath(context)
                    if (target.property is AliasedYawnValueProjector<*, *>) {
                        if (path !in selection.projectionAliases) {
                            report(Reason.UNSELECTED_PROPERTY)
                        }
                        order.compile(context)
                    } else {
                        DistinctPropertyOrder(path, order.direction == YawnQueryOrder.Direction.ASC, selection) {
                            report(Reason.UNSELECTED_PROPERTY)
                        }.nulls(order.nullPrecedence)
                    }
                }
                is YawnQueryOrder.Target.Sql -> when (validation.rule) {
                    Rule.SELECT_LIST -> {
                        report(Reason.SQL_EXPRESSION_REQUIRES_PROJECTION)
                        order.compile(context)
                    }
                    Rule.PROJECTED_COLUMNS -> SqlExpressionOrder(
                        context,
                        target.expression,
                        order.direction,
                        order.nullPrecedence,
                        SqlExpressionOrder.ColumnValidation(selection) { report(Reason.UNSELECTED_PROPERTY) },
                    )
                }
            }
        }
    }

    fun compileProjection(context: YawnCompilationContext): Projection? {
        val compiled = projection?.compile(context)
        if (compiled == null) {
            check(!distinct) { "distinct() requires a projection to be set." }
            return null
        }
        return if (distinct) Projections.distinct(compiled) else compiled
    }

    fun hasSubQuery(): Boolean {
        val criteriaStack = ArrayDeque<YawnQueryCriterion<*>>(criteria + joins.flatMap { it.joinCriteria })

        while (criteriaStack.isNotEmpty()) {
            val criterion = criteriaStack.removeLast()
            when (criterion.yawnRestriction) {
                is YawnQueryRestrictionWithNestedRestriction<*> -> criteriaStack.addAll(
                    criterion.yawnRestriction.criteria,
                )
                is YawnQueryRestriction.YawnQueryRestrictionWithSubQuery<*> -> return true
                else -> continue
            }
        }

        return false
    }
}
