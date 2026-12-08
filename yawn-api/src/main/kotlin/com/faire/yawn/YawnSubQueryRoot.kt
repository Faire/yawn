package com.faire.yawn

import com.faire.yawn.YawnTableDefParent.SubqueryTableDefParent

/**
 * A table that can be used as the root of a sub-query; as returned by [YawnTableRef.forSubQuery].
 *
 * A table definition class can describe the root of a query, the target of a join, and the root of a sub-query;
 * only its [YawnTableDef.parent] telling them apart. This class enshrines the distinction into a type so the
 * sub-query methods can be type safe and refuse a non-valid root at compile time.
 *
 * Note that this holds no table definition, only the means to create one. Each sub-query gets its own, so that no
 * two of them ever share an alias; which means a root can be freely stored and reused, including by a sub-query
 * nested within another one over the same table.
 *
 * @param DEF the table definition of the entity being sub-queried.
 * @param tableName the name of the table being sub-queried, from which its aliases are derived.
 * @param create creates a table definition for the given parent.
 */
class YawnSubQueryRoot<out DEF : YawnTableDef<*, *>>(
    private val tableName: String,
    private val create: (YawnTableDefParent) -> DEF,
) {
    /**
     * Creates the table definition for one sub-query rooted here.
     */
    internal fun newTableDef(): DEF {
        val parent = SubqueryTableDefParent(tableName)
        val tableDef = create(parent)
        check(tableDef.parent === parent) {
            "A sub-query root must create a new table definition, for the parent it is given, on every use."
        }
        return tableDef
    }
}
