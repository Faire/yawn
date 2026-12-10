package com.faire.yawn

import com.faire.yawn.YawnTableDefParent.RootTableDefParent
import com.faire.yawn.criteria.builder.DetachedProjectedYawnBuilder
import com.faire.yawn.criteria.builder.EntityYawnQueryBuilder
import com.faire.yawn.criteria.builder.ProjectedYawnQueryBuilder
import com.faire.yawn.criteria.query.EntityYawnQueryScope
import com.faire.yawn.criteria.query.ProjectedYawnQueryScope
import com.faire.yawn.project.YawnQueryProjection
import com.faire.yawn.query.YawnQuery
import com.faire.yawn.query.YawnQueryFactory

/**
 * Main Yawn entrypoint, allows you to create queries using a provided [YawnQueryFactory].
 */
class Yawn(
    private val queryFactory: YawnQueryFactory,
) {
    fun <T : Any, DEF : YawnEntityTableDef<T, T>> query(
        tableRef: YawnTableRef<T, DEF>,
        lambda: EntityYawnQueryScope<T, DEF>.(tableDef: DEF) -> Unit = {},
    ): EntityYawnQueryBuilder<T, DEF> {
        val tableDef = tableRef.create(parent = RootTableDefParent)
        val query = YawnQuery<T, T>(tableDef.entityClass)
        return EntityYawnQueryBuilder.create(tableDef, queryFactory, query, lambda)
    }

    fun <T : Any, DEF : YawnEntityTableDef<T, T>, PROJECTION : Any?> project(
        tableRef: YawnTableRef<T, DEF>,
        lambda: ProjectedYawnQueryScope<T, T, DEF, PROJECTION>.(
            tableDef: DEF,
        ) -> YawnQueryProjection<T, PROJECTION>,
    ): ProjectedYawnQueryBuilder<T, DEF, PROJECTION> {
        val tableDef = tableRef.create(parent = RootTableDefParent)
        val query = YawnQuery<T, T>(tableDef.entityClass)
        return ProjectedYawnQueryBuilder.create(tableDef, queryFactory, query, lambda)
    }

    companion object {
        fun <T : Any, DEF : YawnEntityTableDef<T, T>, PROJECTION : Any?> createProjectedDetachedCriteria(
            tableRef: YawnTableRef<T, DEF>,
            lambda: ProjectedYawnQueryScope<T, T, DEF, PROJECTION>.(
                tableDef: DEF,
            ) -> YawnQueryProjection<T, PROJECTION>,
        ): DetachedProjectedYawnBuilder<T, T, DEF, PROJECTION> {
            @Suppress("UNCHECKED_CAST") // DEF is YawnEntityTableDef<T, T>, so this cast is safe
            val tableDef = tableRef.forSubQuery<T>().newTableDef() as DEF
            val query = YawnQuery<T, T>(tableDef.entityClass)
            return DetachedProjectedYawnBuilder.create(tableDef, query, lambda)
        }
    }
}
