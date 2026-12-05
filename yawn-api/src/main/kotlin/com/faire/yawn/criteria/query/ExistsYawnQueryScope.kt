package com.faire.yawn.criteria.query

import com.faire.yawn.YawnTableDef
import com.faire.yawn.query.YawnQuery

/**
 * A context providing the DSL for a sub-query that is only ever tested for existence.
 *
 * It supports WHERE (via [addEq], etc.) and JOIN (via [join], etc.), and nothing else: there is no projection to
 * configure, because `EXISTS` asks whether a row is there rather than what is in it, and no ORDER clause, because
 * ordering cannot change that answer.
 *
 * @param T the type of the entity being sub-queried.
 * @param DEF the table definition of the entity being sub-queried.
 */
class ExistsYawnQueryScope<SOURCE : Any, T : Any, DEF : YawnTableDef<SOURCE, T>> private constructor(
    query: YawnQuery<SOURCE, T>,
) : BaseYawnQueryScope<SOURCE, T, DEF>(query),
    YawnQueryScopeWithWhere<SOURCE, T> by YawnQueryScopeWithWhereDelegate(query),
    YawnQueryScopeWithJoin<SOURCE, T> by YawnQueryScopeWithJoinDelegate(query) {
    companion object {
        internal fun <SOURCE : Any, T : Any, DEF : YawnTableDef<SOURCE, T>> applyLambda(
            query: YawnQuery<SOURCE, T>,
            tableDef: DEF,
            lambda: ExistsYawnQueryScope<SOURCE, T, DEF>.(tableDef: DEF) -> Unit,
        ): ExistsYawnQueryScope<SOURCE, T, DEF> {
            return ExistsYawnQueryScope<SOURCE, T, DEF>(query).apply { lambda(tableDef) }
        }
    }
}
