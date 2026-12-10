package com.faire.yawn.criteria.query

import com.faire.yawn.YawnDef
import com.faire.yawn.YawnEntityTableDef
import com.faire.yawn.YawnSubQueryRoot
import com.faire.yawn.criteria.builder.DetachedProjectedYawnBuilder
import com.faire.yawn.criteria.builder.DetachedYawnBuilder
import com.faire.yawn.project.YawnQueryProjection
import com.faire.yawn.query.YawnQuery
import com.faire.yawn.query.YawnQueryWithCriterion

/**
 * An abstract super-class for all Yawn query context DSL classes; not be used directly.
 *
 * These classes provide the context used inside the Yawn criteria builder lambdas, providing methods such as
 * `addEq` and `join` depending on the type of query being built.
 *
 * The full inheritance chain is as follows:
 * * [BaseYawnQueryScope], everyone inherits, includes the general filter methods (`addEq`, etc.)
 * * * [EntityYawnQueryScope], the most common case, adds the join methods
 * * * [ProjectedYawnQueryScope], for defining projections, adds the project methods
 * * * [ProjectionYawnQueryScope], for further refine define projections, no additions
 *
 * @param SOURCE the type of the original table that the criteria is based off of.
 * @param T the type being queried (either a projection or an entity).
 * @param DEF the table or projection definition of the entity being queried.
 */
abstract class BaseYawnQueryScope<SOURCE : Any, T : Any, DEF : YawnDef<SOURCE, T>> protected constructor(
    protected val query: YawnQueryWithCriterion<SOURCE, T>,
) {
    /**
     * Creates a correlatable projected subquery that can be used on the parent query in criteria.
     *
     * @param ST the type of the entity being sub-queried.
     * @param DEF the table definition of the entity being sub-queried.
     * @param PROJECTION the type of the projection being returned by the subquery.
     *
     * @param root the entity being sub-queried, as given by `FooTable.forSubQuery()`. Only an entity can be
     * sub-queried, so this does not accept the definition of an element collection.
     * @param lambda to be used to add criteria to the subquery.
     */
    fun <ST : Any, DEF : YawnEntityTableDef<SOURCE, ST>, PROJECTION : Any?> createProjectedSubQuery(
        root: YawnSubQueryRoot<DEF>,
        lambda: ProjectedYawnQueryScope<SOURCE, ST, DEF, PROJECTION>.(
            tableDef: DEF,
        ) -> YawnQueryProjection<SOURCE, PROJECTION>,
    ): DetachedProjectedYawnBuilder<SOURCE, ST, DEF, PROJECTION> {
        val tableDef = root.newTableDef()
        return DetachedProjectedYawnBuilder.create(tableDef, YawnQuery(tableDef.entityClass), lambda)
    }

    /**
     * Creates a sub-query that selects nothing, for use with `addExists`/`addNotExists`.
     *
     * Use this over [createProjectedSubQuery] whenever the sub-query is only being tested for existence: there is
     * no projection, and the result cannot be handed to a restriction that would try to read one.
     *
     * Note there is deliberately no detached counterpart to this, the way [createProjectedSubQuery] has
     * [com.faire.yawn.Yawn.createProjectedDetachedCriteria]. Projecting nothing means the sub-query can only be
     * tested for existence, and a detached sub-query cannot reference the outer query - so the same answer would
     * apply to every row, making the restriction a constant that selects either everything or nothing.
     *
     * @param root the entity being sub-queried, as given by `FooTable.forSubQuery()`. Only an entity can be
     * sub-queried, so this does not accept the definition of an element collection.
     * @param lambda to be used to add criteria to the subquery.
     */
    fun <ST : Any, DEF : YawnEntityTableDef<SOURCE, ST>> createSubQuery(
        root: YawnSubQueryRoot<DEF>,
        lambda: ExistsYawnQueryScope<SOURCE, ST, DEF>.(tableDef: DEF) -> Unit,
    ): DetachedYawnBuilder<SOURCE, ST, DEF> {
        val tableDef = root.newTableDef()
        return DetachedYawnBuilder.create(tableDef, YawnQuery(tableDef.entityClass), lambda)
    }

    fun <F : Any> nullable(
        column: YawnDef<SOURCE, *>.YawnColumnDef<F>,
    ): YawnDef<SOURCE, *>.YawnColumnDef<F?> {
        // a Long _is_ a Long?
        // a Long? _is not_ a Long
        @Suppress("UNCHECKED_CAST")
        return column as YawnDef<SOURCE, *>.YawnColumnDef<F?>
    }
}
