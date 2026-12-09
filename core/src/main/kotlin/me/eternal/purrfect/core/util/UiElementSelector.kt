package me.eternal.purrfect.core.util

import android.content.res.Resources
import android.view.View
import android.view.ViewGroup

object UiElementSelector {
    private const val PREFIX = "selector:v1|"

    fun isSelector(raw: String?): Boolean = raw?.trim()?.startsWith(PREFIX) == true

    fun normalize(raw: String?): String {
        val clean = raw?.trim().orEmpty()
        return if (clean.startsWith(PREFIX)) clean else ""
    }

    fun build(target: View?, root: View?): String {
        if (target == null || root == null || target === root) return ""
        val anchor = findNearestNamedAncestor(target, root) as? ViewGroup ?: return ""
        val anchorId = getResourceEntryName(anchor).orEmpty()
        if (anchorId.isEmpty()) return ""

        val indexes = mutableListOf<Int>()
        val classes = mutableListOf<String>()
        var current: View? = target
        while (current != null && current !== anchor) {
            val parent = current.parent as? ViewGroup ?: return ""
            val index = parent.indexOfChild(current)
            if (index < 0) return ""
            indexes += index
            classes += current.javaClass.name
            current = parent
        }

        if (indexes.isEmpty()) return ""
        return PREFIX +
            "anchor=${escape(anchorId)}" +
            "|indexes=${indexes.asReversed().joinToString("/")}" +
            "|classes=${escape(classes.asReversed().joinToString("/"))}"
    }

    fun matches(view: View?, selector: String): Boolean {
        val parsed = parse(selector) ?: return false
        if (view == null) return false

        val leafClass = parsed.lastClass()
        if (leafClass == null || !isClassCompatible(leafClass, view.javaClass.name)) return false

        var current: View? = view
        for (i in parsed.indexes.indices.reversed()) {
            val currentView = current ?: return false
            val parent = currentView.parent as? ViewGroup ?: return false
            if (parent.indexOfChild(currentView) != parsed.indexes[i]) return false
            if (!isClassCompatible(parsed.classes[i], currentView.javaClass.name)) return false
            current = parent
        }

        return parsed.anchorId == getResourceEntryName(current)
    }

    fun toDisplayName(selector: String): String {
        val parsed = parse(selector) ?: return selector
        val leaf = parsed.lastClass()?.substringAfterLast('.') ?: "View"
        return "Captured $leaf under #${parsed.anchorId}\n${parsed.indexPath()}"
    }

    fun findNearestNamedAncestor(target: View, root: View): View? {
        var current: View? = target
        while (current != null) {
            if (getResourceEntryName(current) != null) return current
            if (current === root) break
            current = current.parent as? View
        }
        return null
    }

    fun getResourceEntryName(view: View?): String? {
        if (view == null || view.id == View.NO_ID) return null
        return try {
            view.resources?.getResourceEntryName(view.id)
        } catch (_: Resources.NotFoundException) {
            null
        } catch (_: Throwable) {
            null
        }?.takeUnless(::isObfuscatedResourcePlaceholder)
    }

    private fun isObfuscatedResourcePlaceholder(value: String): Boolean {
        return value.endsWith("_resource_name_obfuscated") ||
            value == "0" ||
            value.matches(Regex("\\d+_resource_name_obfuscated"))
    }

    private fun parse(selector: String): ParsedSelector? {
        val clean = normalize(selector)
        if (clean.isEmpty()) return null
        val values = clean.substring(PREFIX.length)
            .split('|')
            .mapNotNull { part ->
                val equals = part.indexOf('=')
                if (equals <= 0) null else part.substring(0, equals) to unescape(part.substring(equals + 1))
            }
            .toMap()

        val anchor = values["anchor"].orEmpty()
        val indexes = values["indexes"].orEmpty()
        val classes = values["classes"].orEmpty()
        if (anchor.isEmpty() || indexes.isEmpty() || classes.isEmpty()) return null

        val parsedIndexes = indexes.split('/').mapNotNull { it.toIntOrNull() }
        val parsedClasses = classes.split('/').filter { it.isNotEmpty() }
        if (parsedIndexes.size != parsedClasses.size || parsedIndexes.isEmpty()) return null
        return ParsedSelector(anchor, parsedIndexes, parsedClasses)
    }

    private fun isClassCompatible(expected: String, actual: String): Boolean {
        if (expected == actual) return true
        if (expected.startsWith("X.") || actual.startsWith("X.")) return true
        if (expected.startsWith("com.snapchat.") && actual.startsWith("com.snapchat.")) return true
        return false
    }

    private fun escape(value: String): String {
        return value
            .replace("%", "%25")
            .replace("|", "%7C")
            .replace("=", "%3D")
            .replace("\n", "%0A")
    }

    private fun unescape(value: String): String {
        return value
            .replace("%0A", "\n")
            .replace("%3D", "=")
            .replace("%7C", "|")
            .replace("%25", "%")
    }

    private data class ParsedSelector(
        val anchorId: String,
        val indexes: List<Int>,
        val classes: List<String>
    ) {
        fun lastClass(): String? = classes.lastOrNull()
        fun indexPath(): String = indexes.joinToString("/")
    }
}
