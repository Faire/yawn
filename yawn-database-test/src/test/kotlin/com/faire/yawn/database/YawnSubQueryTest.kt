package com.faire.yawn.database

import com.faire.yawn.Yawn
import com.faire.yawn.YawnSubQueryRoot
import com.faire.yawn.query.YawnSubQueryRestrictions
import com.faire.yawn.setup.entities.BookTable
import com.faire.yawn.setup.entities.Person
import com.faire.yawn.setup.entities.PersonTable
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.hibernate.sql.JoinType
import org.junit.jupiter.api.Test

internal class YawnSubQueryTest : BaseYawnDatabaseTest() {
    @Test
    fun `yawn query with a sub query using detached criteria`() {
        val selectTolkienNames = Yawn.createProjectedDetachedCriteria(PersonTable) { people ->
            addEq(people.name, "J.R.R. Tolkien")

            project(people.name)
        }

        transactor.open { session ->
            val book = session.query(BookTable) { books ->
                val authors = join(books.author)
                addEq(authors.name, selectTolkienNames)

                addLt(books.numberOfPages, 500)
            }.uniqueResult()!!

            with(book) {
                assertThat(name).isEqualTo("The Hobbit")
                assertThat(author.name).isEqualTo("J.R.R. Tolkien")
            }
        }
    }

    @Test
    fun `yawn query with a sub query using detached criteria with join`() {
        val selectTolkienIds = Yawn.createProjectedDetachedCriteria(PersonTable) { people ->
            addEq(people.name, "J.R.R. Tolkien")
            project(people.id)
        }

        transactor.open { session ->
            val book = session.query(BookTable) { books ->
                addEq(books.author, selectTolkienIds)
                addLt(books.numberOfPages, 500)
            }.uniqueResult()!!

            with(book) {
                assertThat(name).isEqualTo("The Hobbit")
                assertThat(author.name).isEqualTo("J.R.R. Tolkien")
            }
        }
    }

    @Test
    fun `yawn query with a sub query using detached criteria with query-level distinct`() {
        val selectAuthorsStartingWithJ = Yawn.createProjectedDetachedCriteria(PersonTable) { people ->
            addLike(people.name, "J.%")
            project(people.name)
        }.distinct()

        transactor.open { session ->
            val books = session.query(BookTable) { books ->
                val authors = join(books.author)
                addIn(authors.name, selectAuthorsStartingWithJ)
                addLt(books.numberOfPages, 500)
            }.list()

            assertThat(books).hasSize(1)
            with(books.single()) {
                assertThat(name).isEqualTo("The Hobbit")
                assertThat(author.name).isEqualTo("J.R.R. Tolkien")
            }
        }
    }

    @Test
    fun `yawn query with a sub query using detached criteria with left join`() {
        val selectAuthorsWithoutPublisher = Yawn.createProjectedDetachedCriteria(BookTable) { books ->
            val publishers = join(books.publisher, joinType = JoinType.LEFT_OUTER_JOIN)
            addIsNull(publishers.id)
            project(books.author.foreignKey)
        }

        transactor.open { session ->
            val people = session.query(PersonTable) { people ->
                addIn(people.id, selectAuthorsWithoutPublisher)
            }.list()

            assertThat(people).hasSize(1)
            assertThat(people.single().name).isEqualTo("Hans Christian Andersen")
        }
    }

    @Test
    fun `yawn query with a sub query using detached criteria with join criteria`() {
        val selectAuthorsWithoutSimplePublisher = Yawn.createProjectedDetachedCriteria(BookTable) { books ->
            val publishers = join(books.publisher, joinType = JoinType.LEFT_OUTER_JOIN) { publishers ->
                addNotLike(publishers.name, "%-%")
                addNotLike(publishers.name, "% %")
            }
            addIsNull(publishers.id)
            project(books.author.foreignKey)
        }

        transactor.open { session ->
            val people = session.query(PersonTable) { people ->
                addIn(people.id, selectAuthorsWithoutSimplePublisher)
            }.list()

            assertThat(people).hasSize(2)
            assertThat(people.map { it.name }).containsExactlyInAnyOrder("Hans Christian Andersen", "J.R.R. Tolkien")
        }
    }

    @Test
    fun `can find authors of large books using a correlated subquery`() {
        transactor.open { session ->
            // Authors who have written a 500+ page book
            val people = session.query(PersonTable) { people ->
                val selectAuthorsOfLargeBooks = createProjectedSubQuery(BookTable.forSubQuery()) { books ->
                    addEq(books.author.foreignKey, people.id)
                    addGt(books.numberOfPages, 500)
                    project(books.author.foreignKey)
                }

                val selectAuthorsOfRealBooks = createProjectedSubQuery(BookTable.forSubQuery()) { books ->
                    addEq(books.author.foreignKey, people.id)
                    addNotEq(books.name, "Fake book")
                    project(books.author.foreignKey)
                }

                addExists(selectAuthorsOfLargeBooks)
                addExists(selectAuthorsOfRealBooks)
            }.list()

            assertThat(people.single().name).isEqualTo("J.R.R. Tolkien")
        }
    }

    @Test
    fun `can use subquery restrictions within another restriction`() {
        transactor.open { session ->
            // Authors who have written a 500+ page book or who have written a book < 100 pages
            val people = session.query(PersonTable) { people ->
                val hasLargeBook = createSubQuery(BookTable.forSubQuery()) { books ->
                    addEq(books.author.foreignKey, people.id)
                    addGt(books.numberOfPages, 500)
                }

                val hasShortBook = createSubQuery(BookTable.forSubQuery()) { books ->
                    addEq(books.author.foreignKey, people.id)
                    addLe(books.numberOfPages, 100)
                }

                addOr(
                    YawnSubQueryRestrictions.exists(hasLargeBook),
                    YawnSubQueryRestrictions.exists(hasShortBook),
                )
            }.list()

            assertThat(people.map { it.name }).containsExactlyInAnyOrder("J.R.R. Tolkien", "Hans Christian Andersen")
        }
    }

    @Test
    fun `exists on an un-projected subquery with a join`() {
        transactor.open { session ->
            val people = session.query(PersonTable) { people ->
                addExists(BookTable.forSubQuery()) { books ->
                    val publishers = join(books.publisher)
                    addEq(books.author.foreignKey, people.id)
                    addEq(publishers.name, "Penguin")
                }
            }.list()

            assertThat(people.map { it.name })
                .containsExactlyInAnyOrder("J.K. Rowling", "Hans Christian Andersen")
        }
    }

    @Test
    fun `notExists on an un-projected subquery`() {
        transactor.open { session ->
            val people = session.query(PersonTable) { people ->
                addNotExists(BookTable.forSubQuery()) { books ->
                    addEq(books.author.foreignKey, people.id)
                }
            }.list()

            assertThat(people.map { it.name }).doesNotContain(
                "J.R.R. Tolkien",
                "J.K. Rowling",
                "Hans Christian Andersen",
            )
        }
    }

    @Test
    fun `a stored sub-query root can be reused by a nested sub-query`() {
        val bookRoot = BookTable.forSubQuery<Person>()

        transactor.open { session ->
            // Authors of a book whose author also wrote The Hobbit
            val people = session.query(PersonTable) { people ->
                addExists(bookRoot) { books ->
                    addEq(books.author.foreignKey, people.id)
                    addExists(bookRoot) { otherBooks ->
                        addEq(otherBooks.author.foreignKey, books.author.foreignKey)
                        addEq(otherBooks.name, "The Hobbit")
                    }
                }
            }.list()

            assertThat(people.single().name).isEqualTo("J.R.R. Tolkien")
        }
    }

    @Test
    fun `a sub-query root cannot hand out an existing table definition`() {
        transactor.open { session ->
            assertThatThrownBy {
                session.query(PersonTable) { people ->
                    addExists(YawnSubQueryRoot("people") { people }) { p -> addEq(p.name, "J.R.R. Tolkien") }
                }
            }
                .isInstanceOf(IllegalStateException::class.java)
                .hasMessageContaining("new table definition")
        }
    }

    @Test
    fun `can use a correlated subquery within join criteria`() {
        transactor.open { session ->
            // Books with a publisher, joined only when the book itself has 500+ pages
            val books = session.query(BookTable) { books ->
                join(books.publisher) {
                    val selectLargeBook = createProjectedSubQuery(BookTable.forSubQuery()) { otherBooks ->
                        addEq(otherBooks.id, books.id)
                        addGt(otherBooks.numberOfPages, 500)
                        project(otherBooks.id)
                    }

                    addExists(selectLargeBook)
                }
            }.list()

            assertThat(books.map { it.name }).containsExactly("Lord of the Rings")
        }
    }
}
