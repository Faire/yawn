package com.faire.yawn.criteria.builder

import com.faire.yawn.YawnTableDef
import com.faire.yawn.query.YawnCompilationContext
import com.faire.yawn.query.YawnQuery
import com.faire.yawn.query.YawnQueryRestriction.And
import org.hibernate.criterion.DetachedCriteria

/**
 * Anything that compiles to a Hibernate [DetachedCriteria], i.e. a sub-query.
 *
 * Implemented by [DetachedProjectedYawnBuilder], whose projected value a restriction can be compared against.
 *
 * Restrictions that read a value require that class by asking for its projected type; `exists`/`notExists` ask
 * for the base, since neither needs to know about what was selected.
 *
 * Note this takes no type parameters, including no `SOURCE` (it would mean *outer* entity for a correlated sub-query,
 * and the sub-query's *own* entity for a detached one, since a detached sub-query has nothing outer to correlate against).
 */
interface BaseDetachedYawnBuilder {
    fun compile(context: YawnCompilationContext): DetachedCriteria
}

/**
 * Renders [query] as a detached criteria.
 */
internal fun <SOURCE : Any, T : Any> buildDetachedCriteria(
    context: YawnCompilationContext,
    query: YawnQuery<SOURCE, T>,
    tableDef: YawnTableDef<SOURCE, T>,
): DetachedCriteria {
    val alias = checkNotNull(context.generateAlias(tableDef.parent)) { "Unable to alias subquery" }
    val detachedCriteria = DetachedCriteria.forClass(query.clazz, alias)

    for (join in query.joins) {
        val joinAlias = checkNotNull(context.generateAlias(join.parent)) {
            "Unable to alias join in subquery"
        }

        if (join.joinCriteria.isNotEmpty()) {
            val criterion = And(join.joinCriteria)
            detachedCriteria.createAlias(
                join.generatePath(context),
                joinAlias,
                join.joinType,
                criterion.compile(context),
            )
        } else {
            detachedCriteria.createAlias(join.generatePath(context), joinAlias, join.joinType)
        }
    }

    for (criterion in query.criteria.map { it.yawnRestriction.compile(context) }) {
        detachedCriteria.add(criterion)
    }

    for (order in query.orders) {
        detachedCriteria.addOrder(order.compile(context))
    }

    val hibernateProjection = query.compileProjection(context)
    if (hibernateProjection != null) {
        detachedCriteria.setProjection(hibernateProjection)
    }

    return detachedCriteria
}
