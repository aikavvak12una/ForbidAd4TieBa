package com.forbidad4tieba.hook.feature.ui

import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialExportBlock
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialExportPost
import com.forbidad4tieba.hook.ui.UiText.NativeOfflineTrial as Text
import java.io.OutputStream

internal object NativeOfflineThreadExporter {
    private val keyPattern = Regex("[0-9a-f]{64}")
    private val extensions = setOf("jpg", "png", "gif", "webp")

    fun write(
        repository: NativeOfflineArchiveRepository,
        accountId: String,
        threadId: String,
        hostStamp: String,
        emoticons: NativeOfflineArchiveEmoticons? = null,
        openOutput: () -> OutputStream,
    ) {
        val source = checkNotNull(repository.readPortableThread(accountId, threadId, hostStamp)) { "Portable archive unavailable" }
        check(source.content.coverage.canExport) { "Portable archive incomplete" }
        val archive = projectPortable(accountId, source, emoticons)
        val transfer = NativeOfflineArchiveTransfer.export(source)
        NativeOfflineThreadExportArchive.write(archive, openOutput(), transfer)
    }

    fun projectPortable(
        accountId: String,
        saved: NativeOfflineArchiveRepository.LoadedPortableThread,
        emoticons: NativeOfflineArchiveEmoticons? = null,
    ): NativeOfflineThreadExportArchive.ThreadArchive = project(
        accountId, saved.thread, saved.media, saved.avatars, saved.content.posts, saved.content.subposts,
        ::storedAvatarKey, emoticons,
    )

    fun portableReader(
        accountId: String,
        saved: NativeOfflineArchiveRepository.PortableReaderArchive,
        emoticons: NativeOfflineArchiveEmoticons? = null,
        levelIcon: (Int) -> String? = { null },
    ): NativeOfflineThreadExportArchive.ReaderDocument {
        val project = postProjector(saved.media, saved.avatars, ::storedAvatarKey, emoticons)
        return NativeOfflineThreadExportArchive.readerDocument(
            metadata(saved.thread), saved.postHints, saved.thread.defaultSortType, saved.hotOrders,
            canonical = saved.thread.hostStamp == NativeOfflinePortableArchive.STORAGE_KEY,
            subfloors = NativeOfflineThreadExportArchive.ReaderSubfloors(saved.subfloorCounts) { parentId, order, offset, limit ->
                val page = saved.readSubfloor(parentId, order, offset, limit) ?: return@ReaderSubfloors null
                val parent = page.posts.singleOrNull { it.postId == parentId } ?: return@ReaderSubfloors null
                val previews = parent.subposts.associateBy(NativeOfflineTrialExportPost::postId)
                val replies = page.subposts[parentId].orEmpty().map { child ->
                    previews[child.postId]?.let { NativeOfflinePortableArchive.mergeReplyForReading(child, it) } ?: child
                }
                NativeOfflineThreadExportArchive.ReaderSubfloorPage(
                    project(listOf(parent), emptyMap()).single(),
                    project(replies, emptyMap()),
                    page.coverage == NativeOfflinePortableArchive.Coverage.PARTIAL,
                )
            },
            levelIcon = levelIcon,
            onClose = saved::closeSearch,
            search = { query, offset, limit, isCurrent ->
                val page = saved.search(query, offset, limit, isCurrent)
                NativeOfflineThreadExportArchive.ReaderSearchPage(page.hits.map { hit ->
                    NativeOfflineThreadExportArchive.ReaderSearchHit(project(listOf(hit.post), emptyMap()).single(), hit.parentId, hit.parentFloor, hit.page)
                }, page.hasMore)
            },
        ) { postIds ->
            saved.readPage(postIds)?.let { page ->
                NativeOfflineThreadExportArchive.ReaderPage(
                    project(page.posts, page.subposts), page.coverage == NativeOfflinePortableArchive.Coverage.PARTIAL,
                )
            }
        }
    }

    private fun storedAvatarKey(key: String): String? = key.takeIf(keyPattern::matches)

    private fun project(
        accountId: String,
        thread: NativeOfflineArchiveDb.ThreadRecord,
        savedMedia: List<NativeOfflineArchiveMedia>,
        savedAvatars: List<NativeOfflineArchiveMedia>,
        posts: List<NativeOfflineTrialExportPost>,
        subpostsByParent: Map<Long, List<NativeOfflineTrialExportPost>>,
        avatarKey: (String) -> String?,
        emoticons: NativeOfflineArchiveEmoticons?,
    ): NativeOfflineThreadExportArchive.ThreadArchive = NativeOfflineThreadExportArchive.ThreadArchive(
        metadata(thread), postProjector(savedMedia, savedAvatars, avatarKey, emoticons)(posts, subpostsByParent),
    )

    private fun metadata(thread: NativeOfflineArchiveDb.ThreadRecord) =
        NativeOfflineThreadExportArchive.ThreadMetadata(
            threadId = thread.threadId,
            title = thread.title,
            forumName = thread.forumName,
            savedAt = thread.savedAt,
            updatedAt = thread.updatedAt,
            firstSaveInfo = thread.firstSaveInfo,
            lastSaveInfo = thread.lastSaveInfo,
        )

    private fun postProjector(
        savedMedia: List<NativeOfflineArchiveMedia>,
        savedAvatars: List<NativeOfflineArchiveMedia>,
        avatarKey: (String) -> String?,
        emoticons: NativeOfflineArchiveEmoticons?,
    ): (List<NativeOfflineTrialExportPost>, Map<Long, List<NativeOfflineTrialExportPost>>) -> List<NativeOfflineThreadExportArchive.Post> {
        val media = savedMedia.associateBy(NativeOfflineArchiveMedia::key)
        val avatars = savedAvatars.associateBy(NativeOfflineArchiveMedia::key)
        return { posts, subpostsByParent ->
            posts.map { post ->
                toArchivePost(
                    post = post,
                    media = media,
                    avatars = avatars,
                    subposts = subpostsByParent[post.postId].orEmpty(),
                    avatarKey = avatarKey,
                    emoticons = emoticons,
                )
            }
        }
    }

    private fun mergeSubposts(
        inline: List<NativeOfflineTrialExportPost>,
        saved: List<NativeOfflineTrialExportPost>,
    ): List<NativeOfflineTrialExportPost> {
        val merged = inline.associateByTo(LinkedHashMap(), NativeOfflineTrialExportPost::postId)
        saved.forEach { child ->
            val preview = merged[child.postId]
            merged[child.postId] = if (preview == null) child else NativeOfflinePortableArchive.mergeReplyForReading(child, preview)
        }
        return merged.values.toList()
    }

    private fun toArchivePost(
        post: NativeOfflineTrialExportPost,
        media: Map<String, NativeOfflineArchiveMedia>,
        avatars: Map<String, NativeOfflineArchiveMedia>,
        subposts: List<NativeOfflineTrialExportPost>,
        avatarKey: (String) -> String?,
        emoticons: NativeOfflineArchiveEmoticons?,
    ): NativeOfflineThreadExportArchive.Post = NativeOfflineThreadExportArchive.Post(
        postId = post.postId.toString(),
        floor = post.floor.takeIf { it > 0 },
        createdAt = post.createdAt.toLong(),
        authorId = post.authorId,
        agreeCount = post.agreeCount,
        subpostCount = post.subpostCount,
        author = post.author?.let { author ->
            val avatar = author.portraits.asSequence()
                .mapNotNull(avatarKey)
                .mapNotNull(avatars::get)
                .mapNotNull { asset(it, "avatars") }
                .firstOrNull()
            NativeOfflineThreadExportArchive.Author(author.nickname, avatar, author.details)
        },
        content = buildList {
            var index = 0
            while (index < post.content.size) {
                val block = post.content[index++]
                // Older portable rows store a face as its resource name followed by Missing.
                val emoticon = if (block is NativeOfflineTrialExportBlock.Text && block.link == null &&
                    post.content.getOrNull(index) == NativeOfflineTrialExportBlock.Missing
                ) emoticons?.resolve(block.value) else null
                if (emoticon != null) {
                    add(emoticon)
                    index++
                    continue
                }
                add(
                    when (block) {
                        is NativeOfflineTrialExportBlock.Text -> NativeOfflineThreadExportArchive.ContentBlock.Text(block.value, block.link)
                        is NativeOfflineTrialExportBlock.Image -> media[block.key]?.let { image ->
                            asset(image, "images")?.let { NativeOfflineThreadExportArchive.ContentBlock.Image(it, block.alt, block.width, block.height, block.meme) }
                        } ?: NativeOfflineThreadExportArchive.ContentBlock.Missing(Text.EXPORT_MISSING_IMAGE)
                        NativeOfflineTrialExportBlock.Missing -> NativeOfflineThreadExportArchive.ContentBlock.Missing(Text.EXPORT_MISSING_CONTENT)
                    },
                )
            }
        },
        subposts = mergeSubposts(post.subposts, subposts).map { child ->
            toArchivePost(child, media, avatars, emptyList(), avatarKey, emoticons)
        },
    )

    private fun asset(media: NativeOfflineArchiveMedia, directory: String): NativeOfflineThreadExportArchive.Asset? {
        val key = media.key.takeIf(keyPattern::matches) ?: return null
        val full = media.gallery ?: media.beforeOriginal ?: media.fullFile
        val filePath = assetPath(directory, key, full) ?: return null
        val sourceUrl = NativeOfflineArchiveMedia.normalizeSourceUrl(media.sourceUrl)
        val preview = media.inlineFile.takeIf { it.canonicalFile != full.canonicalFile }?.let { file ->
            assetPath("previews", key, file)?.let { path ->
                NativeOfflineThreadExportArchive.Asset(path, file, sourceUrl = sourceUrl)
            }
        }
        val original = media.file.takeIf { media.original }?.let { file ->
            assetPath("originals", key, file)?.let { path ->
                NativeOfflineThreadExportArchive.Asset(path, file, sourceUrl = sourceUrl)
            }
        }
        return NativeOfflineThreadExportArchive.Asset(filePath, full, preview, original, sourceUrl = sourceUrl)
    }

    private fun assetPath(directory: String, key: String, file: java.io.File): String? {
        val extension = file.extension.lowercase()
        if (extension !in extensions) return null
        return "$directory/$key.$extension"
    }
}
