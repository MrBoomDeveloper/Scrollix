package com.mrboomdev.scrollix.data.reddit.network

/**
 * Reddit's internal GraphQL endpoint. The personalized home feeds (`For you`
 * and `Following`) are served from `homeV3` here and do not exist in the public
 * JSON API; the official Android client calls it with the reader's token.
 */
internal const val RedditGraphQlUrl = "https://gql-fed.reddit.com/"

/**
 * One post preview of a `homeV3` feed page.
 *
 * Only the fields the Explore screen renders are selected. The official app
 * asks for the whole SDUI surface (dozens of cells and their fragments), but a
 * feed element is a `PostPreviewComponent` carrying a `Post`, so this subset
 * keeps the answer small without changing which posts the ranking returns.
 */
private const val PostPreviewSelection = """
            __typename
            ... on PostPreviewComponent {
                id
                post {
                    __typename
                    id
                    createdAt
                    title
                    isNsfw
                    isSpoiler
                    score
                    commentCount
                    permalink
                    content { preview markdown }
                    authorInfo {
                        __typename
                        id
                        displayName
                        ... on Redditor { prefixedName icon(maxWidth: 50) { url } }
                    }
                    media {
                        still { content(maxWidth: 320) { url dimensions { width height } } }
                    }
                    ... on SubredditPost {
                        subreddit { name prefixedName styles { primaryColor icon } }
                    }
                }
            }
"""

/**
 * Reddit's ranked `For you` feed. The operation name matches the app's
 * `HomeFeedSdui` query; without a `feedContext` the home variant defaults to
 * `FOR_YOU`, which is how the app asks for this tab.
 */
internal val RedditForYouQuery = """
    query HomeFeedSdui(${'$'}sort: PostFeedSort, ${'$'}time: PostFeedRange, ${'$'}after: String) {
        homeV3 {
            elements(sort: ${'$'}sort, time: ${'$'}time, after: ${'$'}after) {
                pageInfo { endCursor }
                edges { node {$PostPreviewSelection} }
            }
        }
    }
""".trimIndent()

/**
 * The `Following` tab. It is the same `homeV3` connection as `For you`, told
 * apart by the home variant the app sends in `feedContext`.
 */
internal val RedditFollowingQuery = """
    query FollowingFeed(${'$'}feedContext: FeedContextInput, ${'$'}sort: PostFeedSort, ${'$'}time: PostFeedRange, ${'$'}after: String) {
        homeV3(feedContext: ${'$'}feedContext) {
            elements(sort: ${'$'}sort, time: ${'$'}time, after: ${'$'}after) {
                pageInfo { endCursor }
                edges { node {$PostPreviewSelection} }
            }
        }
    }
""".trimIndent()

/** Home variant value for the Following tab, as the app serializes it. */
internal const val RedditFollowingHomeVariant = "FOLLOWING"

/**
 * `PostComments`, the operation the app uses for a post's discussion.
 *
 * The REST answer for `/comments/<id>` is a 403 block for third-party clients
 * even with a signed-in token, so the discussion has to come from the same
 * GraphQL service as the home feeds. `commentForest` already returns the tree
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
