package com.faire.yawn.query

import org.assertj.core.api.Assertions.assertThat
import org.hibernate.NullPrecedence
import org.hibernate.dialect.CockroachDB201Dialect
import org.junit.jupiter.api.Test

internal class CockroachNullOrderingTest {
    @Test
    fun `explicit null precedence adds a separate case expression to the selected column order`() {
        val dialect = CockroachDB201Dialect()
        val column = "books.rating"

        assertThat(dialect.renderOrderByElement(column, null, "asc", NullPrecedence.NONE))
            .isEqualTo("$column asc")
        assertThat(dialect.renderOrderByElement(column, null, "asc", NullPrecedence.LAST))
            .startsWith("case when $column is null then 1 else 0 end,")
            .endsWith("$column asc")
    }
}
