package dev.dsh.mobile.mesh.core.forge

/**
 * A comment on consecutive lines of a file opened in the content viewer.
 *
 * This is deliberately not a [ForgeReviewComment]: a content page has no old/new diff side and
 * no patch hunk to quote. It is the frozen excerpt of the file the reader saw.
 */
data class FileLineComment(
    /** Workspace path shown in the file content page. */
    val path: String,
    val startLine: Int,
    val endLine: Int,
    /** Selected lines exactly as the reader saw them, without line-number gutters. */
    val excerpt: String,
    val body: String = "",
)

/**
 * A comment on a rendered Markdown selection, which has no stable source-line range.
 *
 * The excerpt is the text the reader actually selected; unlike [FileLineComment] there are no
 * line numbers to cite.
 */
data class FileSelectionComment(
    /** Workspace path shown in the file content page. */
    val path: String,
    /** Selected rendered text, without the surrounding Markdown source. */
    val excerpt: String,
    val body: String = "",
)

/**
 * Format a frozen file-content comment for the composer.
 *
 * It mirrors the shape of [formatForgeReviewComment] so a reader's comment arrives with the file,
 * a stable line range, the exact excerpt, and the comment itself. The fence grows past any
 * backtick run inside the excerpt so Markdown code stays inside the block.
 */
fun formatFileLineComment(comment: FileLineComment, index: Int): String {
    val range = if (comment.startLine == comment.endLine) {
        comment.startLine.toString()
    } else {
        "${comment.startLine}-${comment.endLine}"
    }
    return buildString {
        append("## File Comment ").append(index).append('\n')
        append("File: ").append(comment.path).append('\n')
        append("Lines: ").append(range).append('\n')
        append("Content:\n")
        append(fencedText(comment.excerpt)).append('\n')
        append("Comment:\n")
        append(comment.body)
    }
}

/**
 * Format a rendered-Markdown selection as the same `## File Comment` reference shape.
 *
 * There is no reliable source line range for text selected in a rendered document, so the
 * reference carries the file and the selected content instead of inventing lines.
 */
fun formatFileSelectionComment(comment: FileSelectionComment, index: Int): String = buildString {
    append("## File Comment ").append(index).append('\n')
    append("File: ").append(comment.path).append('\n')
    append("Content:\n")
    append(fencedText(comment.excerpt)).append('\n')
    append("Comment:\n")
    append(comment.body)
}

/** Fence an excerpt so any backtick run inside it cannot close the block early. */
private fun fencedText(excerpt: String): String {
    val longestFence = Regex("`+").findAll(excerpt).maxOfOrNull { it.value.length } ?: 0
    val fence = "`".repeat(maxOf(3, longestFence + 1))
    return "$fence" + "text\n" + excerpt + "\n" + fence
}
