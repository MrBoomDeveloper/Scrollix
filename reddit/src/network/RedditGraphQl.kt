package com.mrboomdev.scrollix.data.reddit.network

/**
 * Reddit's internal GraphQL endpoint. The REST answer for a post's discussion
 * is a 403 block for third-party clients, so comments come from here with the
 * reader's token.
 */
internal const val RedditGraphQlUrl = "https://gql-fed.reddit.com/"

/**
 * `PostComments`, the operation the app uses for a post's discussion.
 *
 * The REST answer for `/comments/<id>` is a 403 block for third-party clients
 * even with a signed-in token, so the discussion has to come from the same
 * GraphQL service the official client uses. `commentForest` already returns the tree
 * flattened with a `depth`, which is the shape the read-only screen renders.
 */
internal val RedditPostCommentsQuery = """
    query PostComments(${'$'}id: ID!, ${'$'}maxDepth: Int, ${'$'}count: Int) {
        postInfoById(id: ${'$'}id) {
            __typename
            id
            title
            commentCount
            commentForest(maxDepth: ${'$'}maxDepth, count: ${'$'}count) {
                pageInfo { commentCount hasNextPage }
                trees {
                    depth
                    node {
                        __typename
                        ... on Comment {
                            id
                            createdAt
                            score
                            isRemoved
                            content { markdown }
                            authorInfo {
                                __typename
                                ... on Redditor {
                                    name
                                    prefixedName
                                    icon(maxWidth: 50) { url }
                                }
                            }
                        }
                        ... on DeletedComment { id }
                    }
                }
            }
            ... on SubredditPost {
                authorInfo {
                    __typename
                    ... on Redditor {
                        name
                        prefixedName
                        icon(maxWidth: 50) { url }
                    }
                }
                subreddit { name prefixedName styles { primaryColor icon } }
            }
        }
    }
""".trimIndent()
