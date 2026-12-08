package com.faire.yawn

import com.faire.yawn.YawnTableDefParent.SubqueryTableDefParent
import com.faire.yawn.query.YawnQuery

/**
 * A table definition that can be used as the root of a sub-query; as returned by [YawnTableRef.forSubQuery].
 *
 * A table definition class can describe the root of a query, the target of a join, and the root of a sub-query;
 * only its [YawnTableDef.parent] telling them apart. This class enshrines the distinction into a type so the
 * sub-query methods can be type safe and refuse a non-valid root at compile time.
 *
 * @param DEF the table definition of the entity being sub-queried.
 */
class YawnSubQueryRoot<out DEF : YawnTableDef<*, *>>(
    internal val tableDef: DEF,
) {
    init {
        require(tableDef.parent is SubqueryTableDefParent) {
            """
            A sub-query root must be obtained via forSubQuery().
            A table definition that is the root or a join of a query cannot be sub-queried.
            """.trimIndent()
        }
    }
}

/**
 * Starts the empty query that a sub-query rooted here is built upon.
 */
internal fun <SOURCE : Any, T : Any> YawnSubQueryRoot<YawnEntityTableDef<SOURCE, T>>.newQuery(): YawnQuery<SOURCE, T> {
    return YawnQuery(tableDef.entityClass)
}
