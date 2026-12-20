package com.example.limbuszhcn.mods

import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path

/** A single explicit, byte-pinned stored ZIP carrier. It is not the author 7z.
 * The original 7z stays inert, complete and locally retained. Import verifies
 * every member from the independent read receipt; the notice does not grant trust. */
internal object LeiHengLowHeapTransport {
    const val FORMAT="Unity · 环鸿 0.9（低内存派生 ZIP）"
    const val ZIP_SHA="0846988fd0f9d74ed08e86813fd1c6b7cff22bc41e680b1216b11d44b0e14071"
    const val ZIP_BYTES=146987209L
    const val ORIGINAL_BYTES=23149812L
    private const val PREFIX="BYBUS-LOW-HEAP-DERIVED/"
    const val EMBEDDED=PREFIX+"ORIGINAL/leiheng_v09-author.7z"
    const val NOTICE=PREFIX+"PROVENANCE.json"
    const val PRIVATE_ORIGINAL="verified-author-original.7z"
    private const val ORIGINAL_ROOT="LeiHeng v0.9/"
    private const val SLOT="7c27469e3044a45077a55c54bf396212/c6be430e9fc57b3d0904219cc00ff845"
    const val AUTHOR_ENTRY=ORIGINAL_ROOT+"Assets/Installation/"+SLOT+"/__data"
    const val ROLLBACK_ENTRY=ORIGINAL_ROOT+"Assets/Uninstallation/"+SLOT+"/__data"

    private data class Blob(val bytes:Long,val sha256:String)
    private val required=linkedMapOf(
        "LeiHeng v0.9/Assets/Installation/7c27469e3044a45077a55c54bf396212/c6be430e9fc57b3d0904219cc00ff845/__data" to Blob(104121712L,"0816139206f62697077eb4c5921f20245520ce0c1043afcf7cbef41ee78ef78d"),
        "LeiHeng v0.9/Assets/Installation/7c27469e3044a45077a55c54bf396212/c6be430e9fc57b3d0904219cc00ff845/__info" to Blob(23L,"6d3c4e31f4e8266335105e0edb2c0f3f0fdf64dfca0c4d46959b5ceff01e00eb"),
        "LeiHeng v0.9/Assets/Uninstallation/7c27469e3044a45077a55c54bf396212/c6be430e9fc57b3d0904219cc00ff845/__data" to Blob(19706922L,"ae6aaf8076c7aa6d498ca62615d6a2b430f2f410dca9eadc2408c40b0dd7971f"),
        "LeiHeng v0.9/Assets/Uninstallation/7c27469e3044a45077a55c54bf396212/c6be430e9fc57b3d0904219cc00ff845/__info" to Blob(23L,"6d3c4e31f4e8266335105e0edb2c0f3f0fdf64dfca0c4d46959b5ceff01e00eb"),
        "LeiHeng v0.9/Installer.bat" to Blob(774L,"3996ec445d0a75ac22d25561e6b1819a6b4a0c1f9194b2f40cad16276e39dfea"),
        "LeiHeng v0.9/Missing stuff for Lei-Heng.txt" to Blob(159L,"c4d5117c94a9fee5b40f7e6df57643c40fe03488114418ab3ec71d772bf43e51"),
        "LeiHeng v0.9/READ ME.txt" to Blob(659L,"70087c9f40a4ced16e456f448cb60f27bebb39db31d7903aa7a4e27588942e13"),
        "LeiHeng v0.9/Uninstaller.bat" to Blob(784L,"b825c6503665683dba20ee8919ae3e589d9d35300ac751ee4ef9f0f6cafb8690"),
        EMBEDDED to Blob(ORIGINAL_BYTES,LeiHengExactScene.OUTER),
        NOTICE to Blob(2809L,"0d71a10c334a0e8fec6fe9e6d10538e2e8872dac3e3beca3d0b12989305c169d")
    )

    fun claims(entries:List<String>)=entries.any{it.startsWith(PREFIX,true)}
    fun ownsIdentity(id:String,format:String)=id==ZIP_SHA && format==FORMAT
    fun matches(owner:ModStore.Package,asset:ModStore.Asset)=ownsIdentity(owner.id,owner.format) &&
        owner.dependencies.isEmpty() && owner.assets.singleOrNull()==asset && LeiHengExactScene.reserved(asset)

    fun candidate(source:Path,raw:Path,entries:List<String>,layout:List<InstallerBundles.Entry>):Boolean {
        if(!claims(entries))return false
        require(Files.isRegularFile(source,NOFOLLOW_LINKS) && Files.size(source)==ZIP_BYTES && ModStore.digest(source)==ZIP_SHA) {
            "低内存派生 ZIP 与已核对版本不同，未保存或启用"
        }
        verifyMembers(raw,entries)
        val pair=layout.singleOrNull()
        require(pair?.target==LeiHengExactScene.PC_KEY && pair.path==AUTHOR_ENTRY && pair.reference==ROLLBACK_ENTRY) {
            "低内存派生 ZIP 不是完整的环鸿安装与回滚资源对"
        }
        return true
    }

    fun verifyMembers(raw:Path,entries:List<String>) {
        require(entries.size==required.size && entries.toSet()==required.keys) {
            "低内存派生 ZIP 缺少、重复或包含意外的成员，未启用"
        }
        val root=raw.toRealPath()
        for((relative,expect) in required) {
            val member=raw.resolve(ModStore.safePath(relative))
            require(Files.isRegularFile(member,NOFOLLOW_LINKS) && member.toRealPath().startsWith(root) &&
                Files.size(member)==expect.bytes && ModStore.digest(member)==expect.sha256) {
                "低内存派生 ZIP 中的作者原档或成员字节不符，未启用"
            }
        }
    }

    fun retainOriginal(raw:Path,packageStage:Path) {
        val src=raw.resolve(EMBEDDED)
        val target=packageStage.resolve(PRIVATE_ORIGINAL)
        require(!Files.exists(target,NOFOLLOW_LINKS) && Files.isRegularFile(src,NOFOLLOW_LINKS))
        Files.copy(src,target)
        requireVerifiedOriginal(packageStage)
    }

    fun requireVerifiedOriginal(packageDirectory:Path) {
        val origin=packageDirectory.resolve(PRIVATE_ORIGINAL)
        require(Files.isDirectory(packageDirectory,NOFOLLOW_LINKS) && Files.isRegularFile(origin,NOFOLLOW_LINKS) &&
            origin.toRealPath().startsWith(packageDirectory.toRealPath()) &&
            Files.size(origin)==ORIGINAL_BYTES && ModStore.digest(origin)==LeiHengExactScene.OUTER) {
            "低内存派生 ZIP 附带的原始 7z 已缺失或变化；未启用。请保留已核对的派生 ZIP，删除损坏的本机记录后再导入"
        }
    }
}
