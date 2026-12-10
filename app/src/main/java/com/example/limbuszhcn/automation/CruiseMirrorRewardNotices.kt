package com.example.limbuszhcn.automation

/** Presentation only, after the settlement journal has an observed claim.
 * Currency names, quantities and button labels are not enough to prove ownership.
 */
internal object CruiseMirrorRewardNotices {
    const val POPUP_ROOT = "[Canvas]RatioMainUI/[Rect]PopupRoot/"
    private val variants = setOf("ElementListPopup", "ElementListUIPopup")
    private val listButton = Regex("Button_Type[A-Z]_Ok")
    private val olderButtons = setOf("[Button]Confirm", "btn_confirm", "Button_Confirm", "[Button]OK")

    fun rootSegment(path: String): String? = path.takeIf { it.startsWith(POPUP_ROOT) }
        ?.removePrefix(POPUP_ROOT)?.substringBefore('/')?.takeIf(String::isNotBlank)

    fun dismissal(f: CruiseFrame): CruiseControl? {
        val modalControls = f.controls.filter { rootSegment(it.path) != null }
        val root = modalControls.mapNotNull { rootSegment(it.path) }.distinct().singleOrNull()
            ?: return null
        val owner = root.removeSuffix("(Clone)")
        if (owner !in variants) return null
        val within = POPUP_ROOT + root + "/"
        val candidates = modalControls.filter { control ->
            val parts = control.path.removePrefix(within).split('/')
            val leaf = parts.last()
            val standard = parts.size == 2 && parts.first() == "MainPanel" && listButton.matches(leaf)
            val older = owner == "ElementListUIPopup" && parts.size <= 8 && leaf in olderButtons
            control.id != 0 && (standard || older)
        }
        // Receipt cards may have details or scrolling, but never choose between
        // competing dismissal or cancellation controls.
        if (modalControls.any {
                val leaf = it.path.substringAfterLast('/').lowercase()
                leaf.contains("cancel") || leaf.contains("purchase") || leaf.contains("claim")
            }) return null
        return candidates.singleOrNull()
    }
}
