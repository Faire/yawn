package com.faire.yawn.database

import com.faire.yawn.Yawn
import com.faire.yawn.pagination.PageNumber
import com.faire.yawn.project.YawnSqlScope
import com.faire.yawn.query.YawnQueryOrder
import com.faire.yawn.setup.entities.Book
import com.faire.yawn.setup.entities.BookClubTable
import com.faire.yawn.setup.entities.BookCoverTable
import com.faire.yawn.setup.entities.BookTable
import com.faire.yawn.setup.entities.BookTableDefType
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.hibernate.NullPrecedence
import org.junit.jupiter.api.Test

internal class YawnSqlOrderTest : BaseYawnDatabaseTest() {
    /** Scores rated books by their rating, and unrated ones by their page count. */
    private fun YawnSqlScope<Book>.score(books: BookTableDefType): String {
        return "COALESCE(${books.rating.sql} * 100, ${books.numberOfPages.sql})"
    }

    private val booksByScoreDesc = listOf(
        "Lord of the Rings",
        "The Hobbit",
        "Harry Potter",
        "The Emperor's New Clothes",
        "The Ugly Duckling",
        "The Little Mermaid",
    )

    @Test
    fun `entity query ordered by a COALESCE expression`() {
        transactor.open { session ->
            val descending = session.query(BookTable) { books ->
                order(YawnQueryOrder.desc { score(books) })
            }.list()
            assertThat(descending.map { it.name }).containsExactlyElementsOf(booksByScoreDesc)

            val ascending = session.query(BookTable) { books ->
                order(YawnQueryOrder.asc { score(books) })
            }.list()
            assertThat(ascending.map { it.name }).containsExactlyElementsOf(booksByScoreDesc.reversed())
        }
    }

    @Test
    fun `entity query ordered by a CASE expression on a joined table, mixed with a column order`() {
        transactor.open { session ->
            val books = session.query(BookTable) { books ->
                val authors = join(books.author)
                order(
                    YawnQueryOrder.asc { "CASE WHEN ${authors.name.sql} = 'J.K. Rowling' THEN 0 ELSE 1 END" },
                    YawnQueryOrder.desc(books.name),
                )
            }.list()

            assertThat(books.map { it.name }).containsExactly(
                "Harry Potter",
                "The Ugly Duckling",
                "The Little Mermaid",
                "The Hobbit",
                "The Emperor's New Clothes",
                "Lord of the Rings",
            )
        }
    }

    @Test
    fun `null precedence`() {
        transactor.open { session ->
            fun list(nullPrecedence: NullPrecedence): List<String> {
                return session.query(BookTable) { books ->
                    order(
                        YawnQueryOrder.asc(nullPrecedence) { "${books.rating.sql} * 100" },
                        YawnQueryOrder.asc(books.name),
                    )
                }.list().map { it.name }
            }

            val unrated = listOf(
                "Harry Potter",
                "The Emperor's New Clothes",
                "The Little Mermaid",
                "The Ugly Duckling",
            )
            val rated = listOf("The Hobbit", "Lord of the Rings")

            assertThat(list(NullPrecedence.FIRST)).containsExactlyElementsOf(unrated + rated)
            assertThat(list(NullPrecedence.LAST)).containsExactlyElementsOf(rated + unrated)
        }
    }

    @Test
    fun `entity query builder`() {
        transactor.open { session ->
            val books = session.query(BookTable)
                .applyOrder { YawnQueryOrder.desc { "COALESCE(${rating.sql} * 100, ${numberOfPages.sql})" } }
                .list()

            assertThat(books.map { it.name }).containsExactlyElementsOf(booksByScoreDesc)
        }
    }

    @Test
    fun `projected query ordered by an expression it does not select`() {
        transactor.open { session ->
            val names = session.project(BookTable) { books ->
                order(YawnQueryOrder.desc { score(books) })
                project(books.name)
            }.list()

            assertThat(names).containsExactlyElementsOf(booksByScoreDesc)
        }
    }

    @Test
    fun `projected query builder`() {
        transactor.open { session ->
            val names = session.project(BookTable) { books -> project(books.name) }
                .applyOrders(listOf { YawnQueryOrder.desc { score(this@listOf) } })
                .maxResults(2)
                .list()

            assertThat(names).containsExactly("Lord of the Rings", "The Hobbit")
        }
    }

    @Test
    fun `detached sub query`() {
        var renderedInSubQuery = false
        val bestBookAuthors = Yawn.createProjectedDetachedCriteria(BookTable) { books ->
            val authors = join(books.author)
            addIsNotNull(books.rating)
            order(
                YawnQueryOrder.desc {
                    renderedInSubQuery = true
                    "COALESCE(${books.rating.sql} * 100, LENGTH(${authors.name.sql}))"
                },
            )
            project(authors.name)
        }

        transactor.open { session ->
            val books = session.query(BookTable) { books ->
                val authors = join(books.author)
                addIn(authors.name, bestBookAuthors)
                order(YawnQueryOrder.desc { score(books) })
            }.list()

            assertThat(books.map { it.name }).containsExactly("Lord of the Rings", "The Hobbit")
            // a sub-query's order cannot change which rows it matches, so make sure it was in fact rendered
            assertThat(renderedInSubQuery).isTrue()
        }
    }

    @Test
    fun `list paginated`() {
        transactor.open { session ->
            fun paginate(pageNumber: Int): List<String> {
                return session.query(BookTable)
                    .listPaginated(
                        page = PageNumber.zeroIndexed(pageNumber) / 4,
                        orders = listOf { YawnQueryOrder.desc { score(this@listOf) } },
                    )
                    .map { it.name }
            }

            assertThat(paginate(0)).containsExactlyElementsOf(booksByScoreDesc.take(4))
            assertThat(paginate(1)).containsExactlyElementsOf(booksByScoreDesc.drop(4))
        }
    }

    @Test
    fun `list batched`() {
        transactor.open { session ->
            val books = session.query(BookTable)
                .listBatched(
                    batchSize = 4,
                    orders = listOf { YawnQueryOrder.desc { score(this@listOf) } },
                )

            assertThat(books.map { it.name }).containsExactlyElementsOf(booksByScoreDesc)
        }
    }

    @Test
    fun `list with total results`() {
        transactor.open { session ->
            for (avoidEagerFetchFanout in listOf(false, true)) {
                fun paginate(pageNumber: Int): List<String> {
                    val (total, books) = session.query(BookTable)
                        .listPaginatedWithTotalResults(
                            page = PageNumber.zeroIndexed(pageNumber) / 2,
                            orders = listOf { YawnQueryOrder.desc { score(this@listOf) } },
                            uniqueColumn = { id },
                            avoidEagerFetchFanout = avoidEagerFetchFanout,
                        )
                    assertThat(total).isEqualTo(6)
                    return books.map { it.name }
                }

                assertThat(paginate(0)).containsExactlyElementsOf(booksByScoreDesc.subList(0, 2))
                assertThat(paginate(1)).containsExactlyElementsOf(booksByScoreDesc.subList(2, 4))
                assertThat(paginate(2)).containsExactlyElementsOf(booksByScoreDesc.subList(4, 6))
                assertThat(paginate(3)).isEmpty()
            }
        }
    }

    @Test
    fun `list with total results - avoidEagerFetchFanout orders both the id page and the re-fetched entities`() {
        transactor.open { session ->
            // Descending by the length of the name, then by the name itself: every book club name here has the
            // same length but for "Andersen Fan Club", which is one character longer.
            val (total, bookClubs) = session.query(BookClubTable)
                .listPaginatedWithTotalResults(
                    page = PageNumber.zeroIndexed(0) / 2,
                    orders = listOf(
                        { YawnQueryOrder.desc { "LENGTH(${name.sql})" } },
                        { YawnQueryOrder.desc(name) },
                    ),
                    uniqueColumn = { id },
                    avoidEagerFetchFanout = true,
                )

            assertThat(total).isEqualTo(3)
            assertThat(bookClubs.map { it.name }).containsExactly("Andersen Fan Club", "Tolkien Fan Club")
        }
    }

    @Test
    fun `column and SQL orders can be shared as one list`() {
        transactor.open { session ->
            val orders: List<BookTableDefType.() -> YawnQueryOrder<Book>> = listOf(
                { YawnQueryOrder.asc(originalLanguage) },
                { YawnQueryOrder.desc { "COALESCE(${rating.sql} * 100, ${numberOfPages.sql})" } },
            )

            val books = session.query(BookTable).applyOrders(orders).list()

            assertThat(books.map { it.name }).containsExactly(
                "The Emperor's New Clothes",
                "The Ugly Duckling",
                "The Little Mermaid",
                "Lord of the Rings",
                "The Hobbit",
                "Harry Potter",
            )
        }
    }

    @Test
    fun `ordering does not leak into a cloned builder's original`() {
        transactor.open { session ->
            val base = session.query(BookTable) { books -> addIsNotNull(books.rating) }
            val (_, ordered) = base.listPaginatedWithTotalResults(
                page = PageNumber.zeroIndexed(0) / 2,
                orders = listOf { YawnQueryOrder.asc { score(this@listOf) } },
                uniqueColumn = { id },
            )
            assertThat(ordered.map { it.name }).containsExactly("The Hobbit", "Lord of the Rings")

            // the count half ran on a clone, which must not have been ordered by the page's orders
            assertThat(base.compile().list()).hasSize(2)
        }
    }

    @Test
    fun `a property backed by several columns cannot be a single value`() {
        transactor.open { session ->
            assertThatThrownBy {
                session.query(BookCoverTable) { covers ->
                    order(YawnQueryOrder.asc { "LENGTH(${covers.cid.sql})" })
                }.list()
            }
                .isInstanceOf(IllegalStateException::class.java)
                .hasMessageContaining("Path \"cid\" is a multi-column mapping backed by columns")
                .hasMessageContaining("and thus has no single-value substitute into a SQL expression.")
        }
    }
}
