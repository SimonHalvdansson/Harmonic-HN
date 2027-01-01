package com.simon.harmonichackernews.presentation

import com.simon.harmonichackernews.CommentListDiff
import com.simon.harmonichackernews.CommentThreadFilter
import com.simon.harmonichackernews.data.Comment
import com.simon.harmonichackernews.data.CommentPresentationSnapshot
import com.simon.harmonichackernews.data.CommentSnapshot
import com.simon.harmonichackernews.data.ItemTimeFormatter
import com.simon.harmonichackernews.data.Story
import com.simon.harmonichackernews.data.StorySnapshot
import com.simon.harmonichackernews.data.presentationSnapshot
import com.simon.harmonichackernews.data.toSnapshot
import com.simon.harmonichackernews.data.applySnapshot
import com.simon.harmonichackernews.utils.CommentSorter
import com.simon.harmonichackernews.network.OfficialBranchGap
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class PortableCommentItem(
    val comment: CommentSnapshot,
    val presentation: CommentPresentationSnapshot,
    val isNew: Boolean = false,
    val parentCommentAuthor: String? = null,
) {
    val id: Int get() = comment.id
    val by: String? get() = comment.author
    val parent: Int get() = comment.parentId
    val text: String? get() = comment.text
    val time: Int get() = comment.createdAtEpochSeconds
    val timeFormatted: String get() = ItemTimeFormatter.formatNow(time)
    val kidsIds: List<Int> get() = comment.childIds
    val expandedAnchorText: String? get() = comment.expandedAnchorText
    val expanded: Boolean get() = presentation.expanded
    val depth: Int get() = presentation.depth
    val children: Int get() = presentation.childCount
    val totalReplies: Int get() = presentation.totalReplies
    val sortOrder: Int get() = presentation.sortOrder

    fun isDirectReplyTo(username: String?): Boolean =
        !username.isNullOrEmpty() && username == parentCommentAuthor
}

data class PortableVisibleComment(
    val sourceIndex: Int,
    val comment: PortableCommentItem,
    val subtreeReplyCount: Int,
)

data class PortableCommentThreadState(
    val story: StorySnapshot? = null,
    val allComments: List<PortableCommentItem> = emptyList(),
    val filteredComments: List<PortableCommentItem> = emptyList(),
    val sorting: String = CommentSorter.DEFAULT,
    val opThreadFilterEnabled: Boolean = false,
    val hasCommentsByOp: Boolean = false,
    /** The signed-in user, whose threads [userThreadFilterEnabled] keeps. */
    val accountUser: String? = null,
    val userThreadFilterEnabled: Boolean = false,
    val hasCommentsByUser: Boolean = false,
    val searchQuery: String = "",
    val searchPreparing: Boolean = false,
    val searchResults: List<PortableCommentItem> = emptyList(),
    val searchResultIds: List<Int> = emptyList(),
    val visibleComments: List<PortableVisibleComment> = emptyList(),
    val revision: Long = 0,
)

/** Single-use worker result. The live store takes ownership of the indexes on commit. */
internal class PreparedInitialCommentThread(
    val allComments: List<Comment>,
    val filteredComments: List<Comment>,
    val state: PortableCommentThreadState,
    val visibilityTopology: CommentThreadStore.CommentVisibilityTopology?,
    val initialCommentIds: Set<Int>,
    val commentsById: MutableMap<Int, Comment>,
    val portableItemsById: MutableMap<Int, PortableCommentItem>,
    val searchIndex: Map<Int, SearchableCommentText>,
)

internal data class CommentThreadPreparationInput(
    val state: PortableCommentThreadState,
    val initialCommentIds: Set<Int>?,
    val hideDelayedComments: Boolean,
    val hideDeadComments: Boolean,
    val hideFlaggedComments: Boolean,
    val searchIndex: Map<Int, SearchableCommentText>,
)

/** Canonical portable workflow for comment sorting, filtering, expansion and search. */
class CommentThreadStore {
    val allComments: MutableList<Comment> = mutableListOf()
    val filteredComments: MutableList<Comment> = mutableListOf()

    private var commentsById: MutableMap<Int, Comment> = HashMap()
    // Search, UI and refresh preparation share immutable indexes. Replace them on change.
    private var searchableTextById: Map<Int, SearchableCommentText> = emptyMap()
    private var portableItemsById: MutableMap<Int, PortableCommentItem> = HashMap()
    // Only populated on a detached preparation store. Compare content on the worker so the
    // owner can publish unchanged rows by identity without repeating large text comparisons.
    private var snapshotReuseCandidates: Map<Int, PortableCommentItem>? = null
    private val mutableState = MutableStateFlow(PortableCommentThreadState())
    val state: StateFlow<PortableCommentThreadState> = mutableState.asStateFlow()
    private var currentStory: Story? = null
    private var accountUser: String? = null
    // The presenter may extend this baseline while completing an unviewed initial load.
    private var initialCommentIds: Set<Int>? = null
    internal val hasLoadedComments: Boolean get() = initialCommentIds != null
    private var hideDelayedComments = false
    private var hideDeadComments = true
    private var hideFlaggedComments = false
    private var visibilityTopology: CommentVisibilityTopology? = null
    private var previousVisibilityTopology: CommentVisibilityTopology? = null

    /** Source-compatible name for callers already migrated to immutable snapshots. */
    val portableState: StateFlow<PortableCommentThreadState> get() = state

    fun reset(story: Story?, header: Comment = Comment(), sorting: String = CommentSorter.DEFAULT) {
        initialCommentIds = null
        allComments.clear()
        allComments.add(header)
        commentsById.clear()
        commentsById[header.id] = header
        filteredComments.clear()
        filteredComments.add(header)
        searchableTextById = emptyMap()
        portableItemsById.clear()
        publish(
            story = story,
            sorting = sorting,
            opThreadFilterEnabled = false,
            userThreadFilterEnabled = false,
            searchQuery = "",
            rebuildSearch = true,
            rebuildVisibility = true,
        )
    }

    fun setStory(story: Story?) {
        publish(story = story, rebuildVisibility = true)
    }

    fun replaceParsedComments(
        story: Story?,
        parsedComments: List<Comment>,
        sorting: String,
        collapseTopLevel: Boolean,
    ) {
        val header = allComments.firstOrNull() ?: Comment()
        // A freshly reset thread has no rows to merge. Verify the header's ID, since legacy
        // callers can mutate it between reset and replacement.
        if (commentsById.size == 1 && commentsById[header.id] === header) {
            return appendLoadedComments(story, parsedComments, sorting, collapseTopLevel)
        }
        val nextComments = ArrayList<Comment>(parsedComments.size + 1)
        nextComments.add(header)
        // A legacy caller can change the live header's ID after reset. In that case the
        // merged objects, rather than the accepted incoming IDs, determine the baseline.
        val idsMatch = initialCommentIds != null || commentsById.all { (id, comment) -> id == comment.id }
        val acceptedIds = forEachValidComment(header.id, parsedComments) { parsed ->
            val existing = commentsById[parsed.id]
            if (existing == null) {
                nextComments.add(parsed)
            } else {
                CommentListDiff.updateExistingComment(existing, parsed)
                nextComments.add(existing)
            }
        }
        prepareAndReplace(story, nextComments, if (idsMatch) acceptedIds else null, sorting, collapseTopLevel)
    }

    /** Builds the initial immutable thread snapshot without mutating the live screen store. */
    internal fun prepareInitialParsedComments(
        story: Story?,
        parsedComments: List<Comment>,
        sorting: String,
        collapseTopLevel: Boolean,
    ): PreparedInitialCommentThread {
        val prepared = CommentThreadStore().also { store ->
            store.hideDelayedComments = hideDelayedComments
            store.hideDeadComments = hideDeadComments
            store.hideFlaggedComments = hideFlaggedComments
            store.accountUser = accountUser
            store.reset(story, allComments.firstOrNull() ?: Comment(), sorting)
            store.replaceParsedComments(story, parsedComments, sorting, collapseTopLevel)
        }
        return prepared.preparedThread()
    }

    private fun preparedThread() = PreparedInitialCommentThread(
        allComments = allComments,
        filteredComments = filteredComments,
        state = state.value,
        visibilityTopology = visibilityTopology,
        initialCommentIds = checkNotNull(initialCommentIds),
        commentsById = commentsById,
        portableItemsById = portableItemsById,
        searchIndex = searchableTextById,
    )

    /** Atomically installs a background-prepared initial thread into the live store. */
    internal fun commitPreparedInitialComments(
        story: Story?,
        prepared: PreparedInitialCommentThread,
        sorting: String = prepared.state.sorting,
    ) {
        // Reuse the worker's structural work on the first expansion. The next visibility build
        // still checks every source object, ID and depth in case they changed before commit.
        visibilityTopology = prepared.visibilityTopology
        previousVisibilityTopology = null
        allComments.clear()
        allComments.addAll(prepared.allComments)
        initialCommentIds = prepared.initialCommentIds
        filteredComments.clear()
        filteredComments.addAll(prepared.filteredComments)
        commentsById = prepared.commentsById
        // Initial preparation may retain mutable input comments. A legacy caller can change
        // an ID before commit, in which case the index must use the current IDs as before.
        if (allComments.indices.any { allComments[it].id != prepared.state.allComments[it].id }) {
            commentsById.clear()
            for (comment in allComments) commentsById[comment.id] = comment
        }
        searchableTextById = prepared.searchIndex
        portableItemsById = prepared.portableItemsById
        currentStory = story
        if (sorting != prepared.state.sorting) {
            // A user can change sorting while preparation is running on a worker.
            setSorting(sorting)
            return
        }
        mutableState.value = prepared.state.copy(
            story = story?.toSnapshot(),
            revision = mutableState.value.revision + 1,
        )
    }

    /** Capture on the store's owner; a worker receives no live mutable comments or maps. */
    internal fun capturePreparationInput() = CommentThreadPreparationInput(
        state.value, initialCommentIds, hideDelayedComments, hideDeadComments, hideFlaggedComments, searchableTextById,
    )

    companion object {
        internal fun prepareUpdate(
            input: CommentThreadPreparationInput,
            story: StorySnapshot,
            parsedComments: List<Comment>,
            collapseTopLevel: Boolean,
            preserveExisting: Boolean,
            extendInitialBaseline: Boolean = false,
            preserveTopLevelExpansion: Boolean = false,
            missingBranches: List<OfficialBranchGap> = emptyList(),
            filteredUsers: Set<String> = emptySet(),
        ): PreparedInitialCommentThread {
            val detachedStory = Story().applySnapshot(story)
            val prepared = CommentThreadStore()
            prepared.currentStory = detachedStory
            prepared.initialCommentIds = if (extendInitialBaseline) {
                input.initialCommentIds.orEmpty() + parsedComments.map { it.id }
            } else input.initialCommentIds
            prepared.hideDelayedComments = input.hideDelayedComments
            prepared.hideDeadComments = input.hideDeadComments
            prepared.hideFlaggedComments = input.hideFlaggedComments
            prepared.accountUser = input.state.accountUser
            prepared.mutableState.value = input.state
            prepared.snapshotReuseCandidates = input.state.allComments.associateBy { it.id }
            prepared.searchableTextById = input.searchIndex
            val retained = if (preserveExisting) input.state.allComments
                else input.state.allComments.take(1)
            retained.forEach { item ->
                val comment = item.detachedComment()
                prepared.allComments.add(comment)
                prepared.commentsById[comment.id] = comment
            }
            // Incoming objects can also be retained by cache preparation. Sort and collapse only
            // detached copies so retrying after a UI interaction cannot change that input.
            val incoming = parsedComments.map { comment ->
                comment.detachedCopy().also {
                    if (preserveTopLevelExpansion && collapseTopLevel && it.depth == 0) it.expanded = false
                }
            }
            val restored = if (missingBranches.isEmpty()) incoming else
                fillCachedBranches(incoming, missingBranches, input.state.allComments, filteredUsers)
            prepared.replaceParsedComments(detachedStory, restored, input.state.sorting, collapseTopLevel && !preserveTopLevelExpansion)
            return prepared.preparedThread()
        }

        /** Only failed request slots can reuse old rows. Successful deletions and filters stay removed. */
        private fun fillCachedBranches(fresh: List<Comment>, gaps: List<OfficialBranchGap>,
            previous: List<PortableCommentItem>, filteredUsers: Set<String>): List<Comment> = buildList {
            val blocked = filteredUsers.mapNotNullTo(mutableSetOf()) { it.trim().takeIf(String::isNotEmpty) }
            val previousIndex = previous.indices.associateBy { previous[it].id }
            var offset = 0
            for (gap in gaps) {
                addAll(fresh.subList(offset, gap.insertionIndex))
                offset = gap.insertionIndex
                val start = previousIndex[gap.id]?.takeIf { it > 0 } ?: continue
                val oldDepth = previous[start].depth
                var index = start
                do {
                    val item = previous[index++]
                    if (item.by?.trim() in blocked) {
                        while (index < previous.size && previous[index].depth > item.depth) index++
                    } else {
                        add(item.detachedComment().also { it.depth += gap.depth - oldDepth })
                    }
                } while (index < previous.size && previous[index].depth > oldDepth)
            }
            addAll(fresh.subList(offset, fresh.size))
        }

        private fun PortableCommentItem.detachedComment() = Comment().apply {
            applySnapshot(comment)
            restorePreparedText(comment.text.orEmpty(), comment.expandedAnchorText.orEmpty())
            // Keep null text/expanded-text semantics for headers and deleted placeholders.
            text = comment.text
            expanded = presentation.expanded
            depth = presentation.depth
            children = presentation.childCount
            totalReplies = presentation.totalReplies
            sortOrder = presentation.sortOrder
        }
    }

    fun appendLoadedComments(
        story: Story?,
        loadedComments: List<Comment>,
        sorting: String,
        collapseTopLevel: Boolean,
    ) {
        val header = allComments.firstOrNull() ?: Comment()
        val nextComments = ArrayList<Comment>(loadedComments.size + 1)
        nextComments.add(header)
        val acceptedIds = forEachValidComment(header.id, loadedComments, nextComments::add)
        prepareAndReplace(story, nextComments, acceptedIds, sorting, collapseTopLevel)
    }

    /** Keep the first valid ID, excluding the header. Discard ambiguous subtrees with their root. */
    private inline fun forEachValidComment(
        headerId: Int,
        comments: List<Comment>,
        accept: (Comment) -> Unit,
    ): Set<Int> {
        val seen = HashSet<Int>(comments.size)
        var skippedDepth: Int? = null
        for (comment in comments) {
            if (skippedDepth?.let { comment.depth > it } == true) continue
            skippedDepth = null
            if (comment.id <= 0 || comment.id == headerId || !seen.add(comment.id)) {
                skippedDepth = comment.depth
                continue
            }
            accept(comment)
        }
        return seen
    }

    fun setSorting(sortType: String) {
        CommentSorter.sort(allComments, sortType)
        portableItemsById.clear()
        rebuildFilteredComments()
        publish(sorting = sortType, rebuildSearch = true, rebuildVisibility = true)
    }

    fun setHideDelayedComments(hide: Boolean) {
        if (hideDelayedComments == hide) return
        hideDelayedComments = hide
        rebuildFilteredComments()
        publish(rebuildSearch = true, rebuildVisibility = true)
    }

    fun setHideDeadComments(hide: Boolean) {
        if (hideDeadComments == hide) return
        hideDeadComments = hide
        rebuildFilteredComments()
        publish(rebuildSearch = true, rebuildVisibility = true)
    }

    fun setHideFlaggedComments(hide: Boolean) {
        if (hideFlaggedComments == hide) return
        hideFlaggedComments = hide
        rebuildFilteredComments()
        publish(rebuildSearch = true, rebuildVisibility = true)
    }

    fun toggleExpanded(commentId: Int): Boolean {
        val comment = commentsById[commentId] ?: return false
        comment.expanded = !comment.expanded
        portableItemsById.remove(commentId)
        if (commentsById.size != allComments.size) {
            // Retain legacy mapping semantics for malformed threads containing duplicate IDs.
            publish(rebuildVisibility = true)
        } else {
            val previous = state.value
            val item = portableItem(comment)
            val all = replaceExpandedItem(previous.allComments, item)
            val filtered = if (previous.filteredComments === previous.allComments) {
                all
            } else {
                replaceExpandedItem(previous.filteredComments, item)
            }
            mutableState.value = previous.copy(
                story = currentStory?.toSnapshot(),
                allComments = all,
                filteredComments = filtered,
                searchResults = replaceExpandedItem(previous.searchResults, item),
                visibleComments = buildVisibleComments(filteredComments, filtered, previous.visibleComments),
                revision = previous.revision + 1,
            )
        }
        return comment.expanded
    }

    private fun replaceExpandedItem(
        previous: List<PortableCommentItem>,
        item: PortableCommentItem,
    ): List<PortableCommentItem> {
        val index = previous.indexOfFirst { it.id == item.id }
        if (index < 0) return previous
        return previous.toMutableList().apply { this[index] = item }
    }

    fun expandParents(commentId: Int): Boolean {
        var parentId = commentsById[commentId]?.parent ?: return false
        var expandedAny = false
        val visited = mutableSetOf<Int>()
        while (parentId > 0 && visited.add(parentId)) {
            val parent = commentsById[parentId] ?: break
            if (!parent.expanded) {
                parent.expanded = true
                portableItemsById.remove(parent.id)
                expandedAny = true
            }
            parentId = parent.parent
        }
        if (expandedAny) publish(rebuildVisibility = true)
        return expandedAny
    }

    fun restoreCollapsedComments(collapsedIds: Set<Int>) {
        allComments.forEach { comment ->
            val expanded = comment.id !in collapsedIds
            if (comment.expanded != expanded) {
                comment.expanded = expanded
                portableItemsById.remove(comment.id)
            }
        }
        publish(rebuildVisibility = true)
    }

    fun findComment(commentId: Int): Comment? = commentsById[commentId]

    /** A standalone comment is the thread header, outside the normal comment index. */
    private fun parentCommentAuthor(parentId: Int): String? = when {
        parentId <= 0 -> null
        parentId == currentStory?.id -> currentStory?.takeIf { it.isComment }?.by
        else -> commentsById[parentId]?.by
    }

    fun enableOpThreadFilter(): Boolean {
        val story = currentStory
        if (!CommentThreadFilter.hasCommentsByOp(story, allComments)) return false
        rebuildFilteredComments(opThreadFilterEnabled = true, userThreadFilterEnabled = false)
        publish(opThreadFilterEnabled = true, userThreadFilterEnabled = false, rebuildVisibility = true)
        return true
    }

    fun resetOpThreadFilter() {
        if (!state.value.opThreadFilterEnabled) return
        rebuildFilteredComments(opThreadFilterEnabled = false)
        publish(opThreadFilterEnabled = false, rebuildVisibility = true)
    }

    /** A different account turns the user filter off, since it no longer describes "me". */
    fun setAccountUser(user: String?) {
        val normalized = user?.trim()?.takeIf(String::isNotEmpty)
        if (normalized == accountUser) return
        accountUser = normalized
        rebuildFilteredComments(userThreadFilterEnabled = false)
        publish(userThreadFilterEnabled = false, rebuildVisibility = true)
    }

    fun enableUserThreadFilter(): Boolean {
        if (!CommentThreadFilter.hasCommentsBy(accountUser, allComments)) return false
        rebuildFilteredComments(opThreadFilterEnabled = false, userThreadFilterEnabled = true)
        publish(opThreadFilterEnabled = false, userThreadFilterEnabled = true, rebuildVisibility = true)
        return true
    }

    fun resetUserThreadFilter() {
        if (!state.value.userThreadFilterEnabled) return
        rebuildFilteredComments(userThreadFilterEnabled = false)
        publish(userThreadFilterEnabled = false, rebuildVisibility = true)
    }

    fun setSearchQuery(query: String) {
        publishSearch(query)
    }

    internal fun setSearchPreparing(preparing: Boolean) {
        mutableState.value = state.value.copy(searchPreparing = preparing)
    }

    /** Takes ownership of the completed, read-only index built by CommentSearchSession. */
    internal fun installSearchIndex(
        source: List<PortableCommentItem>,
        index: Map<Int, SearchableCommentText>,
    ) {
        if (state.value.allComments !== source) return
        searchableTextById = index
        publishSearch(state.value.searchQuery, preparing = false)
    }

    private fun publishSearch(query: String, preparing: Boolean = state.value.searchPreparing) {
        val previous = state.value
        val ids = searchResultIds(query)
        mutableState.value = previous.copy(
            searchQuery = query,
            searchPreparing = preparing,
            searchResultIds = ids,
            searchResults = snapshotIds(ids, previous.allComments, previous.searchResults),
        )
    }

    fun notifyCommentsChanged() {
        portableItemsById.clear()
        rebuildFilteredComments()
        publish(rebuildSearch = true, rebuildVisibility = true)
    }

    private fun prepareAndReplace(
        story: Story?,
        comments: MutableList<Comment>,
        acceptedIds: Set<Int>?,
        sorting: String,
        collapseTopLevel: Boolean,
    ) {
        for (index in 1..<comments.size) comments[index].sortOrder = index
        if (sorting != CommentSorter.DEFAULT) CommentSorter.sort(comments, sorting)
        if (collapseTopLevel) {
            for (index in 1..<comments.size) {
                val comment = comments[index]
                if (comment.depth == 0) comment.expanded = false
            }
        }
        allComments.clear()
        allComments.addAll(comments)
        commentsById.clear()
        allComments.forEach { comment -> commentsById[comment.id] = comment }
        if (searchableTextById.keys.any { it !in commentsById }) {
            searchableTextById = searchableTextById.filterKeys { it in commentsById }
        }
        if (initialCommentIds == null) {
            initialCommentIds = acceptedIds ?: comments.subList(1, comments.size).mapTo(HashSet(comments.size)) { it.id }
        }
        portableItemsById.clear()
        rebuildFilteredComments()
        publish(
            story = story,
            sorting = sorting,
            rebuildSearch = true,
            rebuildVisibility = true,
        )
    }

    private fun rebuildFilteredComments(
        opThreadFilterEnabled: Boolean = state.value.opThreadFilterEnabled,
        userThreadFilterEnabled: Boolean = state.value.userThreadFilterEnabled,
    ) {
        // The filters are exclusive; OP wins if a caller ever passes both.
        val filterAuthor = when {
            opThreadFilterEnabled -> currentStory?.by
            userThreadFilterEnabled -> accountUser
            else -> null
        }
        val filteredByAuthor = if (CommentThreadFilter.hasCommentsBy(filterAuthor, allComments)) {
            CommentThreadFilter.buildThreadListFor(filterAuthor, allComments)
        } else {
            allComments
        }
        filteredComments.clear()
        if (hideDelayedComments || hideDeadComments || hideFlaggedComments) {
            filteredByAuthor.filterNotTo(filteredComments) { it.isHiddenPlaceholder() }
        } else {
            filteredComments.addAll(filteredByAuthor)
        }
    }

    private fun searchResultIds(query: String): List<Int> {
        if (allComments.size <= 1) return emptyList()
        val normalizedQuery = query.trim().lowercase()
        // Reopening an empty query still needs to see live ID and placeholder changes.
        // Keep the already published IDs when every row still belongs in the same position.
        val previous = state.value.searchResultIds
        if (normalizedQuery.isEmpty() && previous.size == allComments.size - 1 &&
            previous.indices.all { i ->
                val row = allComments[i + 1]
                row.id == previous[i] && !row.isHiddenPlaceholder()
            }
        ) return previous
        // Build only the IDs consumed by both callers, without copying or filtering the thread
        // into intermediate lists on each query. Blank queries can reserve their maximum size.
        val ids = if (normalizedQuery.isEmpty()) {
            ArrayList<Int>(allComments.size - 1)
        } else {
            ArrayList<Int>()
        }
        for (index in 1..<allComments.size) {
            val comment = allComments[index]
            if (comment.isHiddenPlaceholder()) continue
            if (normalizedQuery.isNotEmpty()) {
                val cached = searchableTextById[comment.id] ?: continue
                if (cached.source != comment.expandedAnchorText.orEmpty() || normalizedQuery !in cached.text) continue
            }
            ids.add(comment.id)
        }
        return ids
    }

    private fun publish(
        story: Story? = currentStory,
        sorting: String = state.value.sorting,
        opThreadFilterEnabled: Boolean = state.value.opThreadFilterEnabled,
        userThreadFilterEnabled: Boolean = state.value.userThreadFilterEnabled,
        searchQuery: String = state.value.searchQuery,
        rebuildSearch: Boolean = false,
        rebuildVisibility: Boolean = false,
    ) {
        val hasCommentsByOp = CommentThreadFilter.hasCommentsByOp(story, allComments)
        val hasCommentsByUser = CommentThreadFilter.hasCommentsBy(accountUser, allComments)
        val opThreadFilterActive = opThreadFilterEnabled && hasCommentsByOp
        val userThreadFilterActive = userThreadFilterEnabled && hasCommentsByUser && !opThreadFilterActive
        if (opThreadFilterActive != opThreadFilterEnabled || userThreadFilterActive != userThreadFilterEnabled) {
            rebuildFilteredComments(opThreadFilterActive, userThreadFilterActive)
        }
        val previous = state.value
        val resultIds = if (rebuildSearch || searchQuery != previous.searchQuery) {
            searchResultIds(searchQuery)
        } else {
            previous.searchResultIds
        }
        val revision = previous.revision + 1
        currentStory = story
        portableItemsById.keys.retainAll(commentsById.keys)
        val allSnapshots = snapshotList(allComments, previous.allComments)
        // The legacy lists must remain independently mutable. Their immutable snapshots can
        // share storage when no rows were filtered out, even with placeholder filters enabled.
        val filteredSnapshots = if (filteredComments == allComments) {
            allSnapshots
        } else {
            snapshotList(filteredComments, previous.filteredComments)
        }
        val searchSnapshots = snapshotIds(resultIds, allSnapshots, previous.searchResults)
        val visibleSnapshots = if (rebuildVisibility) {
            buildVisibleComments(filteredComments, filteredSnapshots, previous.visibleComments)
        } else {
            refreshVisibleSnapshots(previous.visibleComments)
        }
        val nextState = PortableCommentThreadState(
            story = story?.toSnapshot(),
            allComments = allSnapshots,
            filteredComments = filteredSnapshots,
            sorting = sorting,
            opThreadFilterEnabled = opThreadFilterActive,
            hasCommentsByOp = hasCommentsByOp,
            accountUser = accountUser,
            userThreadFilterEnabled = userThreadFilterActive,
            hasCommentsByUser = hasCommentsByUser,
            searchQuery = searchQuery,
            searchPreparing = previous.searchPreparing,
            searchResults = searchSnapshots,
            searchResultIds = resultIds,
            visibleComments = visibleSnapshots,
            revision = revision,
        )
        mutableState.value = nextState
    }

    private fun snapshotList(
        comments: List<Comment>,
        previous: List<PortableCommentItem>,
    ): List<PortableCommentItem> = identityPreservingMap(comments, previous, ::portableItem)

    private fun snapshotIds(
        ids: List<Int>,
        all: List<PortableCommentItem>,
        previous: List<PortableCommentItem>,
    ): List<PortableCommentItem> {
        // A blank search usually contains the whole thread except for its header. Resolve IDs
        // through the index as in partial searches, since legacy callers can mutate live IDs.
        val wholeThread = ids.isNotEmpty() && ids.size == all.lastIndex && ids.indices.all { index ->
            commentsById[ids[index]]?.id == all[index + 1].id
        }
        if (wholeThread) {
            if (previous.size == ids.size && ids.indices.all { previous[it] === all[it + 1] }) return previous
            return all.subList(1, all.size)
        }
        return identityPreservingMap(ids, previous) { id -> portableItem(commentsById.getValue(id)) }
    }

    private fun <Source, Snapshot> identityPreservingMap(
        source: List<Source>,
        previous: List<Snapshot>,
        transform: (Source) -> Snapshot,
    ): List<Snapshot> {
        if (source.size != previous.size) {
            return source.mapTo(ArrayList(source.size), transform)
        }
        for (index in source.indices) {
            val item = transform(source[index])
            if (previous[index] !== item) {
                return ArrayList<Snapshot>(source.size).apply {
                    addAll(previous.subList(0, index))
                    add(item)
                    for (remainingIndex in index + 1 until source.size) {
                        add(transform(source[remainingIndex]))
                    }
                }
            }
        }
        return previous
    }

    private fun refreshVisibleSnapshots(
        previous: List<PortableVisibleComment>,
    ): List<PortableVisibleComment> {
        previous.forEachIndexed { index, visible ->
            val item = portableItem(commentsById.getValue(visible.comment.id))
            if (item !== visible.comment) {
                return ArrayList<PortableVisibleComment>(previous.size).apply {
                    addAll(previous.subList(0, index))
                    add(visible.copy(comment = item))
                    for (remainingIndex in index + 1 until previous.size) {
                        val remaining = previous[remainingIndex]
                        val remainingItem = portableItem(
                            commentsById.getValue(remaining.comment.id),
                        )
                        add(
                            if (remainingItem === remaining.comment) remaining
                            else remaining.copy(comment = remainingItem),
                        )
                    }
                }
            }
        }
        return previous
    }

    private fun portableItem(comment: Comment): PortableCommentItem =
        portableItemsById.getOrPut(comment.id) {
            val item = PortableCommentItem(
                comment = comment.toSnapshot(),
                presentation = comment.presentationSnapshot(),
                parentCommentAuthor = parentCommentAuthor(comment.parent),
                isNew = comment !== allComments.firstOrNull() &&
                    initialCommentIds?.let { comment.id !in it } == true,
            )
            snapshotReuseCandidates?.get(comment.id)?.takeIf { it == item } ?: item
        }

    private fun buildVisibleComments(
        source: List<Comment>,
        snapshots: List<PortableCommentItem>,
        previous: List<PortableVisibleComment>,
    ): List<PortableVisibleComment> {
        if (source.size <= 1) {
            visibilityTopology = null
            previousVisibilityTopology = null
            return emptyList()
        }

        // Keep the current and previous filtered variants so hiding/showing placeholder comments can
        // reuse both. Validate either entry before reuse: legacy comments can still be mutated.
        val topology = visibilityTopology?.takeIf { it.matches(source) } ?: run {
            val next = previousVisibilityTopology?.takeIf { it.matches(source) }
                ?: CommentVisibilityTopology(source)
            previousVisibilityTopology = visibilityTopology
            visibilityTopology = next
            next
        }
        // The flattened thread is in parent-before-child order. Cache each parent's visibility so
        // descendants do not repeatedly walk the same ancestor chain.
        val visibleByIndex = BooleanArray(source.size)
        var visibleCount = 0
        for (index in 1..<source.size) {
            val parent = topology.parentIndexes[index]
            val visible = when {
                parent < 0 -> true
                !source[parent].expanded -> false
                else -> {
                    val preceding = topology.visibilityParentIndexes[index]
                    if (preceding in 1..<index) visibleByIndex[preceding]
                    else topology.isVisible(parent)
                }
            }
            visibleByIndex[index] = visible
            if (visible) visibleCount++
        }

        val visibleComments = ArrayList<PortableVisibleComment>(visibleCount)
        var previousIndex = 0
        for (index in 1..<source.size) {
            if (!visibleByIndex[index]) continue
            while (previousIndex < previous.size && previous[previousIndex].sourceIndex < index) {
                previousIndex++
            }
            val old = previous.getOrNull(previousIndex)
            val item = snapshots[index]
            val replies = topology.subtreeEndExclusive[index] - index - 1
            visibleComments += if (old?.sourceIndex == index && old.comment === item &&
                old.subtreeReplyCount == replies
            ) old else PortableVisibleComment(index, item, replies)
        }
        return visibleComments
    }

    internal class CommentVisibilityTopology(source: List<Comment>) {
        private val comments = source.toList()
        private val ids = IntArray(source.size)
        private val depths = IntArray(source.size)
        private val parentIds = IntArray(source.size)
        private val distinctIdCount: Int
        val parentIndexes: IntArray
        val subtreeEndExclusive = IntArray(source.size) { source.size }
        val visibilityParentIndexes = IntArray(source.size) { -1 }

        init {
            val indexesById = HashMap<Int, Int>(source.size)
            for (index in source.indices) {
                val comment = source[index]
                ids[index] = comment.id
                depths[index] = comment.depth
                parentIds[index] = comment.parent
                // Capture the preceding parent's position before recording this ID. The
                // completed map also resolves parents that are missing or appear later.
                if (index > 0 && comment.parent != -1) {
                    visibilityParentIndexes[index] = indexesById[comment.parent] ?: -1
                }
                indexesById[comment.id] = index
            }
            distinctIdCount = indexesById.size
            // Resolve the remaining links once so the ID map can be released. With duplicate
            // IDs, the last parent's expansion can differ from the preceding parent's visibility.
            parentIndexes = if (distinctIdCount == source.size) {
                visibilityParentIndexes
            } else {
                IntArray(source.size) { -1 }
            }
            for (index in source.indices) {
                if (parentIndexes[index] < 0 && parentIds[index] != -1) {
                    parentIndexes[index] = indexesById[parentIds[index]] ?: -1
                }
            }
            val openAncestors = IntArray(source.size)
            var openCount = 0
            for (index in 1..<source.size) {
                val depth = depths[index]
                while (openCount > 0 && depths[openAncestors[openCount - 1]] >= depth) {
                    subtreeEndExclusive[openAncestors[--openCount]] = index
                }
                openAncestors[openCount++] = index
            }
        }

        fun matches(source: List<Comment>): Boolean {
            if (source.size != comments.size) return false
            for (index in source.indices) {
                val comment = source[index]
                if (comment !== comments[index] || comment.id != ids[index] ||
                    comment.depth != depths[index] || comment.parent != parentIds[index]
                ) return false
            }
            return true
        }

        fun isVisible(index: Int): Boolean {
            var current = index
            repeat(distinctIdCount) {
                current = parentIndexes[current]
                if (current < 0) return true
                if (!comments[current].expanded) return false
            }
            return true
        }
    }

    private fun Comment.isHiddenPlaceholder(): Boolean {
        // Direct equality rejects ordinary posts by length. A string switch hashes the full text.
        val raw = text ?: return false
        // The shortest placeholder is "[dead]". Most replies start with ordinary text.
        if (raw.length < 6 || (raw[0] != '[' && !raw[0].isWhitespace())) return false
        val value = raw.trim()
        return (hideDeadComments && value == "[dead]") ||
            (hideDelayedComments && value == "[delayed]") ||
            (hideFlaggedComments && value == "[flagged]")
    }
}

internal data class SearchableCommentText(val source: String, val text: String)
