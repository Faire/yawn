package com.faire.yawn.query

/**
 * Opt-in validation for projected DISTINCT queries. The rule determines which orders are flagged.
 * The callback determines whether to report a violation or stop the query by throwing.
 */
class YawnDistinctOrderValidation(
    val rule: Rule,
    val onViolation: (Violation) -> Unit,
) {
    enum class Rule {
        /** Allow SQL expressions whose tracked column references are all selected. */
        PROJECTED_COLUMNS,

        /** Require an explicitly selected property or projection alias. */
        SELECT_LIST,
    }

    data class Violation(
        val entityClass: Class<*>,
        val orderPosition: Int,
        val reason: Reason,
    )

    enum class Reason {
        UNSELECTED_PROPERTY,
        SQL_EXPRESSION_REQUIRES_PROJECTION,
    }
}
