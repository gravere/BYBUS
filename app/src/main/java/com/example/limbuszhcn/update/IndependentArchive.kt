package com.example.limbuszhcn.update

/** A user-operated fallback. The store page may require its own confirmation.
 * Never treat a web page, a store client or a challenge response as an APK. */
internal data class IndependentArchive(val version:String,val fileId:String) {
    val page:String get() = "$LISTING/$fileId-x"
    fun matches(installed:String?,release:GameRelease?):Boolean =
        GameVersion.valid(version) && release?.newerThan(version)!=true &&
            (installed==null || GameVersion.compare(version,installed)==1)

    companion object {
        const val LISTING="https://limbus-company.en.uptodown.com/android/download"
        private val variant=Regex(Regex.escape(LISTING)+"""/[1-9]\d{0,14}-x""")
        fun allowed(url:String)=variant.matches(url)

        private val title=Regex("""<h1\s+id="detail-app-name"\s+data-code="1272469"\s+data-file-id="([1-9]\d{0,14})">\s*Limbus Company\s*</h1>\s*</a>\s*<div class="version">([0-9.]+)</div>""")
        private fun cell(name:String,value:String)=Regex("""<th(?: scope="row")?>\s*""" + Regex.escape(name) +
            """\s*</th>\s*<td>\s*""" + Regex.escape(value) + """\s*</td>""")
        private val identity=cell("Package Name",PlayListing.PACKAGE)
        private val architecture=Regex("""<th(?: scope="row")?>\s*Architecture\s*</th>\s*<td>\s*([^<]{1,90})\s*</td>""")
        private fun hasArm64(html:String):Boolean {
            val row=architecture.findAll(html).singleOrNull()?:return false
            val abis=row.groupValues[1].split(',').map{it.trim()}
            return "arm64-v8a" in abis && abis.all{it=="arm64-v8a"||it=="armeabi-v7a"} &&
                abis.distinct().size==abis.size
        }
        private val type=cell("File type","XAPK")
        fun parse(html:String):IndependentArchive {
            require(html.length<=PlayListing.MAX_BYTES && identity.containsMatchIn(html) &&
                hasArm64(html) && type.containsMatchIn(html))
            val (id,version)=title.findAll(html).single().destructured
            require(GameVersion.valid(version) && html.contains("data-download-version=\"$id\"") &&
                html.contains("class=\"button variants\""))
            return IndependentArchive(version,id)
        }
    }
}
