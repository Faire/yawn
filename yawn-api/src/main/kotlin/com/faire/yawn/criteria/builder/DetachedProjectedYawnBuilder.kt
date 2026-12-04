package com.faire.yawn.criteria.builder

import com.faire.yawn.YawnTableDef
import com.faire.yawn.criteria.query.ProjectedYawnQueryScope
import com.faire.yawn.project.YawnQueryProjection
import com.faire.yawn.query.YawnCompilationContext
import com.faire.yawn.query.YawnQuery
import org.hibernate.criterion.DetachedCriteria

/**
 * A builder for detached Yawn queries with projections.
 *
 * Note that since we are projection, the [RETURNS] type parameter will be different from [T]
 *
 * @param T the type of the entity being queried
 * @param DEF the table definition of the entity being queried
 * @param RETURNS the type being projected to
 */
class DetachedProjectedYawnBuilder<SOURCE : Any, T : Any, DEF : YawnTableDef<SOURCE, T>, RETURNS>(
    val query: YawnQuery<SOURCE, T>,
    private val tableDef: DEF,
) : BaseYawnBuilder<DetachedProjectedYawnBuilder<SOURCE, T, DEF, RETURNS>>(),
    YawnBuilderWithDistinct<DetachedProjectedYawnBuilder<SOURCE, T, DEF, RETURNS>>,
    BaseDetachedYawnBuilder {

    override fun builderReturn(): DetachedProjectedYawnBuilder<SOURCE, T, DEF, RETURNS> {
        return this
    }

    override fun distinct(distinct: Boolean): DetachedProjectedYawnBuilder<SOURCE, T, DEF, RETURNS> {
        query.distinct = distinct
        return builderReturn()
    }

    override fun compile(context: YawnCompilationContext): DetachedCriteria {
        return buildDetachedCriteria(context, query, tableDef)
    }

    // to be used by `create` only
    internal fun applyFilter(
        lambda:
        ProjectedYawnQueryScope<SOURCE, T, DEF, RETURNS>.(tableDef: DEF) -> YawnQueryProjection<SOURCE, RETURNS>,
    ) {
        ProjectedYawnQueryScope.applyLambda<SOURCE, T, DEF, RETURNS>(query) {
            check(query.projection == null) { "At most one projection can be configured per query." }
            val projection = lambda(tableDef)
            query.projection = projection
        }
    }

    companion object {
        fun <SOURCE : Any, T : Any, DEF : YawnTableDef<SOURCE, T>, PROJECTION : Any?> create(
            tableDef: DEF,
            query: YawnQuery<SOURCE, T>,
            lambda: ProjectedYawnQueryScope<SOURCE, T, DEF, PROJECTION>.(
                tableDef: DEF,
            ) -> YawnQueryProjection<SOURCE, PROJECTION>,
        ): DetachedProjectedYawnBuilder<SOURCE, T, DEF, PROJECTION> {
            val criteria = DetachedProjectedYawnBuilder<SOURCE, T, DEF, PROJECTION>(query, tableDef)
            criteria.applyFilter(lambda)
            return criteria
        }
    }
}
