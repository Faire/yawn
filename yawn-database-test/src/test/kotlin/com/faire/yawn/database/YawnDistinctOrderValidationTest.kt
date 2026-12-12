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
import com.faire.yawn.setup.entities.BookCoverTable
import com.faire.yawn.setup.entities.BookTable
import com.faire.yawn.setup.hibernate.YawnTestQueryFactory
import com.faire.yawn.setup.hibernate.YawnTestSession
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.hibernate.exception.SQLGrammarException
import org.junit.jupiter.api.Test

internal class YawnDistinctOrderValidationTest : BaseYawnDatabaseTest() {
    @Test
    fun `only the opted-in distinct query reports an unselected property`() {
        transactor.open { session ->
            val violations = mutableListOf<Violation>()
            val yawn = session.validatingYawn(Rule.SELECT_LIST) { violations.add(it) }

            assertThatThrownBy {
                session.yawn.project(BookTable) { books ->
                    order(YawnQueryOrder.asc(books.name))
                    project(books.rating)
                }.distinct().list()
            }.isInstanceOf(SQLGrammarException::class.java)
            val query = yawn.project(BookTable) { books ->
                order(YawnQueryOrder.asc(books.rating), YawnQueryOrder.asc(books.name))
                project(books.rating)
            }
            assertThat(query.list()).hasSize(6)
            assertThat(violations).isEmpty()

            assertThatThrownBy { query.distinct().list() }.isInstanceOf(SQLGrammarException::class.java)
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

            assertThat(result).containsExactly(0L, 9L, 10L)
        }
    }

    @Test
    fun `strict mode flags projecting the original SQL value instead of the returned order alias`() {
        transactor.open { session ->
            val violations = mutableListOf<Violation>()
            val yawn = session.validatingYawn(Rule.SELECT_LIST) { violations.add(it) }

            yawn.project(BookTable) { books ->
                val score = sqlValue<Long> { "COALESCE(${books.rating.sql}, 0)" }
                orderAscBy(score)
                project(score)
            }.distinct().compile()

            assertThat(violations).containsExactly(Violation(Book::class.java, 1, Reason.UNSELECTED_PROPERTY))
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
                yawn.query(BookTable) { books -> addIn(books.name, subquery) }.list()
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

    @Test
    fun `ordering by a composite key accepts all components selected individually`() {
        transactor.open { session ->
            val result = session.validatingYawn(Rule.SELECT_LIST).project(BookCoverTable) { covers ->
                order(YawnQueryOrder.asc(covers.cid))
                project(YawnProjections.pair(covers.cid.bookId, covers.cid.ownerId))
            }.distinct().list()

            assertThat(result).isNotEmpty()
        }
    }

    @Test
    fun `ordering by a composite key rejects a missing component`() {
        transactor.open { session ->
            assertThatThrownBy {
                session.validatingYawn(Rule.SELECT_LIST).project(BookCoverTable) { covers ->
                    order(YawnQueryOrder.asc(covers.cid))
                    project(covers.cid.bookId)
                }.distinct().list()
            }.isInstanceOf(IllegalStateException::class.java).hasMessage(Reason.UNSELECTED_PROPERTY.name)
        }
    }

    @Test
    fun `selecting the whole composite key covers an ordered component`() {
        transactor.open { session ->
            val result = session.validatingYawn(Rule.SELECT_LIST).project(BookCoverTable) { covers ->
                order(YawnQueryOrder.asc(covers.cid.bookId))
                project(covers.cid)
            }.distinct().list()

            assertThat(result).isNotEmpty()
        }
    }

    @Test
    fun `join alias matching a selected root property does not make the joined column selected`() {
        transactor.open { session ->
            assertThatThrownBy {
                session.validatingYawn(Rule.SELECT_LIST).project(BookCoverTable) { covers ->
                    val books = join(covers.book)
                    order(YawnQueryOrder.asc(books.name))
                    project(covers.b)
                }.distinct().list()
            }.isInstanceOf(IllegalStateException::class.java).hasMessage(Reason.UNSELECTED_PROPERTY.name)
        }
    }

    @Test
    fun `raw SQL order checks its resolved column when a join alias matches a root property`() {
        transactor.open { session ->
            assertThatThrownBy {
                session.validatingYawn(Rule.PROJECTED_COLUMNS).project(BookCoverTable) { covers ->
                    val books = join(covers.book)
                    order(YawnQueryOrder.asc { "LENGTH(${books.name.sql})" })
                    project(covers.b)
                }.distinct().list()
            }.isInstanceOf(IllegalStateException::class.java).hasMessage(Reason.UNSELECTED_PROPERTY.name)
        }
    }

    @Test
    fun `same column name from a different table is not selected`() {
        transactor.open { session ->
            assertThatThrownBy {
                session.validatingYawn(Rule.SELECT_LIST).project(BookTable) { books ->
                    val authors = join(books.author)
                    order(YawnQueryOrder.asc(authors.id))
                    project(books.id)
                }.distinct().list()
            }.isInstanceOf(IllegalStateException::class.java).hasMessage(Reason.UNSELECTED_PROPERTY.name)
        }
    }

    private fun YawnTestSession.validatingYawn(
        rule: Rule,
        onViolation: (Violation) -> Unit = { error(it.reason.name) },
    ): Yawn = Yawn(YawnTestQueryFactory(session, YawnDistinctOrderValidation(rule, onViolation)))
}
