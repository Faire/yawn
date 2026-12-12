package com.faire.yawn.setup.hibernate

import com.faire.yawn.YawnTableDef
import com.faire.yawn.query.CompiledYawnQuery
import com.faire.yawn.query.YawnCompilationContext
import com.faire.yawn.query.YawnDistinctOrderValidation
import com.faire.yawn.query.YawnLockMode
import com.faire.yawn.query.YawnQuery
import com.faire.yawn.query.YawnQueryFactory
import com.faire.yawn.query.YawnQueryRestriction.And
import org.hibernate.LockMode
import org.hibernate.Session

internal class YawnTestQueryFactory(
    val session: Session,
    private val distinctOrderValidation: YawnDistinctOrderValidation? = null,
) : YawnQueryFactory {
    override fun <T : Any> compile(query: YawnQuery<*, T>, tableDef: YawnTableDef<*, *>): CompiledYawnQuery<T> {
        val context = YawnCompilationContext.fromQuery(query, distinctOrderValidation)

        @Suppress("DEPRECATION")
        val rawQuery = context.generateAlias(tableDef)
            ?.let { rootAlias ->
                session.createCriteria(query.clazz, rootAlias)
            }
            ?: session.createCriteria(query.clazz)

        for (hint in query.queryHints) {
            rawQuery.addQueryHint(hint.hint)
        }

        for (join in query.joins) {
            val alias = checkNotNull(context.generateAlias(join.parent)) {
                "Unable to generate alias for join"
            }

            if (join.joinCriteria.isNotEmpty()) {
                val criterion = And(join.joinCriteria)
                rawQuery.createAlias(join.generatePath(context), alias, join.joinType, criterion.compile(context))
            } else {
                rawQuery.createAlias(join.generatePath(context), alias, join.joinType)
            }
        }

        for (criterion in query.criteria.map { it.yawnRestriction.compile(context) }) {
            rawQuery.add(criterion)
        }

        for (order in query.compileOrders(context)) {
            rawQuery.addOrder(order)
        }

        val maxResults = query.maxResults
        if (maxResults != null) {
            rawQuery.setMaxResults(maxResults)
        }
        val offset = query.offset
        if (offset != null) {
            rawQuery.setFirstResult(offset)
        }

        val hibernateProjection = query.compileProjection(context)
        if (hibernateProjection != null) {
            rawQuery.setProjection(hibernateProjection)
        }

        val lockMode = query.lockMode
        if (lockMode != null) {
            rawQuery.setLockMode(lockMode.toHibernateLockMode())
        }

        return YawnTestCompiledQuery(rawQuery)
    }
}

/**
 * Maps [YawnLockMode] to Hibernate's [LockMode].
 */
private fun YawnLockMode.toHibernateLockMode(): LockMode = when (this) {
    YawnLockMode.NONE -> LockMode.NONE
    YawnLockMode.PESSIMISTIC_READ -> LockMode.PESSIMISTIC_READ
    YawnLockMode.PESSIMISTIC_WRITE -> LockMode.PESSIMISTIC_WRITE
    YawnLockMode.PESSIMISTIC_WRITE_NOWAIT -> LockMode.UPGRADE_NOWAIT
}
