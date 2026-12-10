package com.faire.yawn.query

import com.faire.yawn.YawnTableDef
import com.faire.yawn.project.YawnPathProvider
import com.faire.yawn.project.YawnSqlScope
import org.hibernate.NullPrecedence
import org.hibernate.NullPrecedence.NONE
import org.hibernate.criterion.Order

/**
 * Part of an [YawnQuery] representing each single ORDER BY clause.
 *
 * Compiles into a Hibernate's [Order].
 * It restricts construction of this class by requiring the [SOURCE] of the query.
 *
 * What it orders by is its [target], which is either:
 * * a property, usually a [YawnTableDef.ColumnDef]; or
 * * a raw SQL expression, e.g. a `COALESCE(...)` or a `CASE WHEN ...`, which the query does not need to select. That
 *   makes it usable in queries that return entities, as well as in projected queries and detached sub-queries.
 *
 * Build either with [asc]/[desc]:
 *
 * ```
 * session.query(BookTable) { books ->
 *     order(
 *         YawnQueryOrder.desc { "COALESCE(${books.rating.sql}, 0)" },
 *         YawnQueryOrder.asc(books.name),
 *     )
 * }.list()
 * ```
 *
 * To order by a projected/aggregate expression that the query also selects (e.g. ordering grouped rows by
 * `max(createdAt)`), use the [com.faire.yawn.criteria.query.orderAscBy]/[com.faire.yawn.criteria.query.orderDescBy]
 * extension functions rather than constructing a [YawnQueryOrder] directly.
 *
 * @property target what to order by, either a property or a raw SQL expression
 * @property direction the direction by which to order, either ascending or descending
 * @property nullPrecedence the precedence of null values, either first, last, or none
 */
data class YawnQueryOrder<SOURCE : Any>(
    val target: Target<SOURCE>,
    val direction: Direction,
    val nullPrecedence: NullPrecedence = NONE,
) {
    constructor(
        property: YawnPathProvider<SOURCE>,
        direction: Direction,
        nullPrecedence: NullPrecedence = NONE,
    ) : this(Target.Property(property), direction, nullPrecedence)

    /**
     * Sort direction, either ascending or descending.
     */
    enum class Direction {
        ASC,
        DESC,
    }

    /**
     * What a [YawnQueryOrder] orders by.
     */
    sealed class Target<SOURCE : Any> {
        /**
         * Compiles into a Hibernate's [Order] on this target, for the [direction] and [nullPrecedence] of the
         * [YawnQueryOrder] it belongs to.
         */
        internal abstract fun compile(
            context: YawnCompilationContext,
            direction: Direction,
            nullPrecedence: NullPrecedence,
        ): Order

        /**
         * Orders by a property, resolved by its path. A property backed by several columns (a composite key, say)
         * orders by each of them in turn.
         */
        data class Property<SOURCE : Any>(
            val property: YawnPathProvider<SOURCE>,
        ) : Target<SOURCE>() {
            override fun compile(
                context: YawnCompilationContext,
                direction: Direction,
                nullPrecedence: NullPrecedence,
            ): Order {
                val path = property.generatePath(context)
                return when (direction) {
                    Direction.ASC -> Order.asc(path).nulls(nullPrecedence)
                    Direction.DESC -> Order.desc(path).nulls(nullPrecedence)
                }
            }
        }

        /**
         * Orders by a raw SQL expression, which is only rendered into the ORDER BY clause, and not selected.
         *
         * The expression is built by [expression] rather than supplied up front, because the ORM will only resolve
         * an entity property to its physical column while it is rendering the query. That is what makes
         * [YawnSqlScope.sql] possible.
         *
         * Note that this cannot use structural equality the way [Property] does, since [expression] is a function.
         */
        class Sql<SOURCE : Any>(
            val expression: YawnSqlScope<SOURCE>.() -> String,
        ) : Target<SOURCE>() {
            override fun compile(
                context: YawnCompilationContext,
                direction: Direction,
                nullPrecedence: NullPrecedence,
            ): Order {
                return SqlExpressionOrder(context, expression, direction, nullPrecedence)
            }
        }
    }

    fun compile(context: YawnCompilationContext): Order {
        return target.compile(context, direction, nullPrecedence)
    }

    companion object {
        fun <SOURCE : Any> asc(
            property: YawnPathProvider<SOURCE>,
            nullPrecedence: NullPrecedence = NONE,
        ): YawnQueryOrder<SOURCE> {
            return YawnQueryOrder(property, Direction.ASC, nullPrecedence)
        }

        fun <SOURCE : Any> desc(
            property: YawnPathProvider<SOURCE>,
            nullPrecedence: NullPrecedence = NONE,
        ): YawnQueryOrder<SOURCE> {
            return YawnQueryOrder(property, Direction.DESC, nullPrecedence)
        }

        /**
         * Orders by a raw SQL expression, ascending.
         *
         * Reference columns through [YawnSqlScope.sql], which substitutes the physical column backing a property,
         * already qualified by its table's alias:
         *
         * ```
         * order(YawnQueryOrder.asc { "COALESCE(${books.rating.sql}, 0)" })
         * ```
         *
         * Note that raw SQL cannot bind parameters, so any value in [expression] is inlined verbatim; never
         * interpolate untrusted input into it. Yawn also takes the expression at face value: it is up to you to
         * ensure it is valid SQL for a single ORDER BY element (do not add a direction, or a second,
         * comma-separated element).
         */
        fun <SOURCE : Any> asc(
            nullPrecedence: NullPrecedence = NONE,
            expression: YawnSqlScope<SOURCE>.() -> String,
        ): YawnQueryOrder<SOURCE> {
            return YawnQueryOrder(Target.Sql(expression), Direction.ASC, nullPrecedence)
        }

        /** Descending counterpart of the [asc] taking a raw SQL expression. */
        fun <SOURCE : Any> desc(
            nullPrecedence: NullPrecedence = NONE,
            expression: YawnSqlScope<SOURCE>.() -> String,
        ): YawnQueryOrder<SOURCE> {
            return YawnQueryOrder(Target.Sql(expression), Direction.DESC, nullPrecedence)
        }
    }
}
