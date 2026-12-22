package com.example.limbuszhcn.automation

import org.json.JSONTokener

/** Strict, bounded JSON with ordered objects on both Android and the host JVM. */
internal data class CruiseJsonNumber(val text:String)
internal class CruiseJsonImport(private val text:String,private val preserveNumbers:Boolean=false,private val library:Boolean=false) {
    private var at=0
    private var nodes=0
    private fun invalid():Nothing=throw IllegalArgumentException("JSON 配置格式不正确")
    private fun space(){while(at<text.length&&text[at] in " \t\r\n")at++}
    private fun take(c:Char):Boolean{space();return if(text.getOrNull(at)==c){at++;true}else false}
    private fun expect(c:Char){if(!take(c))invalid()}
    fun read():Map<String,Any?> {
        require(text.length<=(if(library)10 else 1)*AalcImport.MAX_BYTES){"配置文件超过 1 MB"}
        val value=value(0);space()
        if(at!=text.length||value !is Map<*,*>)invalid()
        @Suppress("UNCHECKED_CAST") return value as Map<String,Any?>
    }
    private fun value(depth:Int):Any? {
        require(if(library) depth<=40 && ++nodes<=500000 else depth<=12&&++nodes<=20000){"配置内容过多"}
        space()
        return when(text.getOrNull(at)) {
            '{'->{
                at++;val values=linkedMapOf<String,Any?>()
                if(!take('}')) {
                    do {
                        space();val key=string()
                        require(key.length in 1..160){"配置键过长"}
                        require(!values.containsKey(key)){"配置包含重复键"}
                        expect(':');values[key]=value(depth+1)
                    }while(take(','))
                    expect('}')
                }
                values
            }
            '['->{
                at++;val values=mutableListOf<Any?>()
                if(!take(']')){do{values+=value(depth+1)}while(take(','));expect(']')}
                values
            }
            '"'->string()
            else->{
                val start=at
                while(at<text.length&&text[at] !in " \t\r\n,]}")at++
                when(val token=text.substring(start,at)) {
                    "true"->true
                    "false"->false
                    "null"->null
                    else->{
                        if(!NUMBER.matches(token))invalid()
                        token.toLongOrNull()?:token.toDoubleOrNull()?.also{if(!it.isFinite())invalid()}
                            ?.let{if(preserveNumbers)CruiseJsonNumber(token) else it}?:invalid()
                    }
                }
            }
        }
    }
    private fun string():String {
        val start=at
        if(text.getOrNull(at++)!='"')invalid()
        while(at<text.length)when(val c=text[at++]) {
            '"'->{
                val result=JSONTokener(text.substring(start,at)).nextValue() as? String?:invalid()
                require(result.length<=8192&&!result.contains('\u0000')){"配置文字过长或含无效字符"}
                return result
            }
            '\\'->when(text.getOrNull(at++)) {
                '"','\\','/','b','f','n','r','t'->Unit
                'u'->repeat(4){if(text.getOrNull(at++)?.let{it in "0123456789abcdefABCDEF"}!=true)invalid()}
                else->invalid()
            }
            else->if(c.code<32)invalid()
        }
        invalid()
    }
    companion object {
        val NUMBER=Regex("-?(?:0|[1-9][0-9]*)(?:\\.[0-9]+)?(?:[eE][+-]?[0-9]+)?")
        // Keep legacy YAML flow maps with unquoted keys on the YAML path.
        fun isObject(text:String)=text.trimStart().let{it.startsWith('{')&&it.drop(1).trimStart().firstOrNull() in listOf('"','}',null)}
    }
}
