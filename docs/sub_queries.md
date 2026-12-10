# Sub-queries

How do sub-queries work on **Yawn**? As with our other APIs, it is actually heavily inspired by Hibernate, but comes with type-safety on top. Currently,
**Yawn** supports creating projected detached criteria that can be used in type-safe sub-query restrictions.

We support two types of sub-queries:

- Detached Sub-queries, which are created outside any query (or even transaction), and can even be reused.
- Correlated Sub-queries, which are created within a query and can access context of that query.

## Detached Sub-queries

You can call `Yawn.createProjectedDetachedCriteria(tableRef, query)` in order to construct a detached criteria. You can then use it from within a transaction in
a restriction.

```kotlin
    // outside the transaction
    val selectAuthorsStartingWithJ = Yawn.createProjectedDetachedCriteria(PersonTable) { people ->
        addLike(people.name, "J.%")
        project(people.name)
    }.distinct()

    // within your transaction
    val books = yawn.query(BookTable) { books ->
        val authors = join(books.author)
        addIn(authors.name, selectAuthorsStartingWithJ)
        addLt(books.numberOfPages, 500)
    }.list()
```

## Correlated Sub-queries

Within a query, you can create a sub-query that can access the context of the parent query. This is called a "correlated sub-query".

The table being sub-queried is always given as `FooTable.forSubQuery()`. A table definition from the outer query, such
as its root or one of its joins, is not accepted and will not compile.

```kotlin
val people = session.query(PersonTable) { people ->
    val selectAuthorsOfLargeBooks = createProjectedSubQuery(BookTable.forSubQuery()) { books ->
        addEq(books.author.foreignKey, people.id) // access people from outer query
        addGt(books.numberOfPages, 500)
        project(books.author.foreignKey)
    }

    addExists(selectAuthorsOfLargeBooks)
}.list()
```

### Testing for existence

A sub-query that is only tested with `addExists` / `addNotExists` does not need a projection; you can easily create
one inline:

```kotlin
val people = session.query(PersonTable) { people ->
    addExists(BookTable.forSubQuery()) { books ->
        addEq(books.author.foreignKey, people.id)
        addGt(books.numberOfPages, 500)
    }
}.list()
```

Or, when you need the sub-query as a value (e.g. to combine on logical expressions), build it with `createSubQuery`:

```kotlin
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
```

A sub-query built this way cannot be passed to a restriction that reads a value, such as `addIn` or `addEq`; those
require a projected sub-query. There is no detached equivalent, because a detached sub-query cannot reference the
outer query, so its existence would be the same for every row.

## Risks

While **Yawn** provides guarantees through the type system that a sub-query is only used against columns of the correct
type, it *cannot* guarantee that the sub-query only returns 1 row. This means that if a sub-query is used in an `addEq`
restriction and it returns multiple results, your database will likely fail and an exception will be thrown in your
application. See [#96](https://github.com/Faire/yawn/issues/96) for more details.
