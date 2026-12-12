package com.faire.yawn.database

import com.faire.yawn.Yawn
import com.faire.yawn.criteria.query.orderAscBy
import com.faire.yawn.project.YawnProjections
import com.faire.yawn.query.YawnDistinctOrderValidation
import com.faire.yawn.query.YawnDistinctOrderValidation.Reason
import com.faire.yawn.query.YawnDistinctOrderValidation.Rule
import com.faire.yawn.query.YawnDistinctOrderValidation.Violation
import com.faire.yawn.query.YawnQueryOrder
import com.faire.yawn.setup.entities.Book
import com.faire.yawn.setup.entities.BookTable
import com.faire.yawn.setup.hibernate.YawnTestQueryFactory
import com.faire.yawn.setup.hibernate.YawnTestSession
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

internal class YawnDistinctOrderValidationTest : BaseYawnDatabaseTest() {
    @Test
    fun `only the opted-in distinct query reports an unselected property`() {
        transactor.open { session ->
            val violations = mutableListOf<Violation>()
            val yawn = session.validatingYawn(Rule.SELECT_LIST) { violations.add(it) }

            session.yawn.project(BookTable) { books ->
                order(YawnQueryOrder.asc(books.name))
                project(books.rating)
            }.distinct().compile()
            val query = yawn.project(BookTable) { books ->
                order(YawnQueryOrder.asc(books.rating), YawnQueryOrder.asc(books.name))
                project(books.rating)
            }
            query.compile()
            assertThat(violations).isEmpty()

            query.distinct().compile()
            assertThat(violations).containsExactly(Violation(Book::class.java, 2, Reason.UNSELECTED_PROPERTY))
        }
    }

    @Test
    fun `strict mode allows ordering by a projected alias`() {
        transactor.open { session ->
            val yawn = session.validatingYawn(Rule.SELECT_LIST)

            val result = yawn.project(BookTable) { books ->
                val score = orderAscBy(sqlValue<Long> { "COALESCE(${books.rating.sql}, 0)" })
                project(score)
            }.distinct().list()

            assertThat(result).hasSize(3)
        }
    }

    @Test
    fun `strict audit reports a raw SQL order but leaves its execution unchanged`() {
        transactor.open { session ->
            val violations = mutableListOf<Violation>()
            val yawn = session.validatingYawn(Rule.SELECT_LIST) { violations.add(it) }

            val scores = yawn.project(BookTable) { books ->
                order(YawnQueryOrder.asc { "COALESCE(${books.rating.sql}, 0)" })
                project(books.rating)
            }.distinct().list()

            assertThat(scores).hasSize(3)
            val expected = Violation(Book::class.java, 1, Reason.SQL_EXPRESSION_REQUIRES_PROJECTION)
            assertThat(violations).containsExactly(expected)
        }
    }

    @Test
    fun `projected-columns rule checks references in the actual SQL rendering`() {
        transactor.open { session ->
            val yawn = session.validatingYawn(Rule.PROJECTED_COLUMNS)
            var renders = 0
            val query = yawn.project(BookTable) { books ->
                order(
                    YawnQueryOrder.asc {
                        renders++
                        "COALESCE(${books.rating.sql}, 0)"
                    },
                )
                project(books.rating)
            }.distinct()
            query.compile()
            assertThat(renders).isZero()
            assertThat(query.list()).hasSize(3)
            assertThat(renders).isEqualTo(1)

            assertThatThrownBy {
                yawn.project(BookTable) { books ->
                    order(YawnQueryOrder.asc { "COALESCE(${books.rating.sql}, 0)" })
                    project(books.name)
                }.distinct().list()
            }.hasMessageContaining(Reason.UNSELECTED_PROPERTY.name)
        }
    }

    @Test
    fun `detached criteria inherit validation and can fail before execution`() {
        transactor.open { session ->
            val yawn = session.validatingYawn(Rule.SELECT_LIST)
            val subquery = Yawn.createProjectedDetachedCriteria(BookTable) { books ->
                order(YawnQueryOrder.asc(books.rating))
                project(books.name)
            }.distinct()

            assertThatThrownBy {
                yawn.query(BookTable) { books -> addIn(books.name, subquery) }.compile()
            }.isInstanceOf(IllegalStateException::class.java).hasMessage(Reason.UNSELECTED_PROPERTY.name)
        }
    }

    @Test
    fun `strict mode recognizes joined properties and grouped columns`() {
        transactor.open { session ->
            val result = session.validatingYawn(Rule.SELECT_LIST).project(BookTable) { books ->
                val authors = join(books.author)
                order(YawnQueryOrder.asc(authors.name))
                project(YawnProjections.groupBy(authors.name))
            }.distinct().list()

            assertThat(result).hasSize(3)
        }
    }

    private fun YawnTestSession.validatingYawn(
        rule: Rule,
        onViolation: (Violation) -> Unit = { error(it.reason.name) },
    ): Yawn = Yawn(YawnTestQueryFactory(session, YawnDistinctOrderValidation(rule, onViolation)))
}
