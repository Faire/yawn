package com.faire.yawn.criteria.builder

import com.faire.yawn.YawnTableDef
import com.faire.yawn.criteria.query.ExistsYawnQueryScope
import com.faire.yawn.project.ProjectionLeaf
import com.faire.yawn.project.ProjectionNode
import com.faire.yawn.project.ProjectorResolver
import com.faire.yawn.project.ResolvedProjectionAdapter
import com.faire.yawn.project.YawnQueryProjection
import com.faire.yawn.project.YawnValueProjector
import com.faire.yawn.query.YawnCompilationContext
import com.faire.yawn.query.YawnQuery
import org.hibernate.criterion.DetachedCriteria

/**
 * A builder for a sub-query that projects nothing, and so can only be tested for existence.
 *
 * Unlike [DetachedProjectedYawnBuilder] there is no `RETURNS` type parameter, because nothing is selected for a
 * caller to read: the only thing asked of the sub-query is whether it matches a row. That is also what keeps it
 * out of every restriction that compares against a projected value - those ask for a
 * [DetachedProjectedYawnBuilder] and this is not one - and why it offers no `distinct`, which cannot change
 * whether a row exists.
 *
 * @param T the type of the entity being sub-queried.
 * @param DEF the table definition of the entity being sub-queried.
 */
class DetachedYawnBuilder<SOURCE : Any, T : Any, DEF : YawnTableDef<SOURCE, T>> private constructor(
    private val query: YawnQuery<SOURCE, T>,
    private val tableDef: DEF,
) : BaseDetachedYawnBuilder {
    override fun compile(context: YawnCompilationContext): DetachedCriteria {
        return buildDetachedCriteria(context, query, tableDef)
    }

    companion object {
        fun <SOURCE : Any, T : Any, DEF : YawnTableDef<SOURCE, T>> create(
            tableDef: DEF,
            query: YawnQuery<SOURCE, T>,
            lambda: ExistsYawnQueryScope<SOURCE, T, DEF>.(tableDef: DEF) -> Unit,
        ): DetachedYawnBuilder<SOURCE, T, DEF> {
            ExistsYawnQueryScope.applyLambda(query, tableDef, lambda)
            query.projection = existenceMarker()
            return DetachedYawnBuilder(query, tableDef)
        }

        /**
         * Hibernate cannot render a sub-query with no projection at all, and a row count would be worse than
         * useless - `EXISTS (SELECT count(*) ...)` is true for every row, since an aggregate always returns one.
         * So Yawn uses a literal, which is selected and never read. This is equivalent to:
         *
         * ```sql
         * SELECT * FROM people
         * WHERE EXISTS (SELECT 1 FROM books WHERE books.author_id = people.id)
         * ```
         */
        private fun <SOURCE : Any> existenceMarker(): YawnQueryProjection<SOURCE, Int> {
            val projector = YawnValueProjector<SOURCE, Int> {
                ProjectionNode.Value(ProjectionLeaf.SqlValue({ "1" }, Int::class))
            }
            return ResolvedProjectionAdapter(ProjectorResolver<SOURCE>().resolve(projector))
        }
    }
}
