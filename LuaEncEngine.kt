package com.anhdepzai.luaenc

import java.security.SecureRandom

object LuaEncEngine {
    private const val KEY_LEN = 16
    private const val HASH_MOD = 2147483629L

    const val DEFAULT_HEADER = """

-- ==========================================
-- Made by ANHDEPZAI (anh2k9VN)
-- Zalo: 0334741203
-- Telegram chat: t.me/anhdepzai360
-- Telegram: t.me/anhdepzai36
-- Tik tok: https://www.tiktok.com/@anh_dep_zai36?_r=1&_t=ZS-9BTutYlqnhM
-- Discord: https://discord.gg/sJdZuHVf
-- ==========================================
"""

    data class EncryptResult(
        val outputText: String,
        val hash: Long,
        val byteCount: Int
    )

    private fun randomBytes(rng: SecureRandom, n: Int): IntArray =
        IntArray(n) { rng.nextInt(255) + 1 }

    private fun encodeStrings(text: String, key: IntArray): String {
        val n = key.size
        return text.mapIndexed { idx, ch ->
            ((ch.code and 0xFF) xor key[idx % n]).toString()
        }.joinToString(",")
    }

    private fun toEscaped(bytes: IntArray): String = buildString(bytes.size * 4) {
        for (b in bytes) append(String.format("\\%03d", b and 0xFF))
    }

    private fun keyToLua(key: IntArray): String =
        key.joinToString(",", prefix = "{", postfix = "}")

    private fun luaQuote(raw: String): String = buildString(raw.length + 16) {
        append('"')
        for (ch in raw) {
            when (ch) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> {
                    if (ch.code < 32 || ch.code == 127) {
                        append(String.format("\\%03d", ch.code and 0xFF))
                    } else {
                        append(ch)
                    }
                }
            }
        }
        append('"')
    }

    fun encryptSourceToLoader(
        sourceCode: String,
        keepHeader: Boolean = true,
        textWrapperComment: Boolean = true,
        customHeader: String? = null
    ): EncryptResult {
        val cleanSource = if (sourceCode.startsWith("\uFEFF")) sourceCode.substring(1) else sourceCode
        val rawBytes = cleanSource.toByteArray(Charsets.UTF_8)

        val rng = SecureRandom()
        val key = randomBytes(rng, KEY_LEN)
        val salt = rng.nextInt(255) + 1
        val n = key.size

        val enc = IntArray(rawBytes.size)
        var hash = 0L

        for (i in rawBytes.indices) {
            val b = rawBytes[i].toInt() and 0xFF
            val k = key[i % n] xor (((i + 1) * 17 + salt) and 0xFF)
            enc[i] = b xor k
            hash = (hash * 131L + b) % HASH_MOD
        }

        val secrets = listOf(
            "Script bi loi hoac bi sua doi" to randomBytes(rng, 8),
            "loadstring" to randomBytes(rng, 8),
            "load" to randomBytes(rng, 8),
            "table" to randomBytes(rng, 8),
            "concat" to randomBytes(rng, 8),
            "tostring" to randomBytes(rng, 8)
        )
        val encSecrets = secrets.map { (str, k) -> encodeStrings(str, k) }

        val bodyTemplate = """
local _x=function(a,b)
if bit32 and bit32.bxor then return bit32.bxor(a,b) end
if bit and bit.bxor then return bit.bxor(a,b) end
local r=0
for i=0,7 do local p=2^i
if ((a/p)%2>=1)~=((b/p)%2>=1) then r=r+p end end
return r end

local _d=function(str,key)
local t={}
for x in str:gmatch('%d+') do t[#t+1]=tonumber(x) end
local o={}
for i=1,#t do o[i]=string.char(_x(t[i],key[(i-1)%#key+1])) end
return table.concat(o) end

local _K=__KEY__
local _B=__B__
local _S=__SALT__
local _C=__HASH__

local _e  = _d(__E_ERR__,__K_ERR__)
local _l  = _d(__E_LOADSTR__,__K_LOADSTR__)
local _l2 = _d(__E_LOAD__,__K_LOAD__)
local _t  = _d(__E_TABLE__,__K_TABLE__)
local _c  = _d(__E_CONCAT__,__K_CONCAT__)
local _ts = _d(__E_TOSTRING__,__K_TOSTRING__)

local _n=#_K
local _o={}
local _h=0
for i=1,#_B do
  local kk=_x(_K[(i-1)%_n+1],(i*17+_S)%256)
  local cc=_x(_B:byte(i),kk)
  _o[i]=string.char(cc)
  _h=(_h*131+cc)%2147483629
end

if _h~=_C then error(_e) end

local _loader = _G[_l] or _G[_l2]
local _tab = _G[_t]
local _cat = _tab[_c]
local _fn,_err = _loader(_cat(_o))
if not _fn then error(_ts(_err)) end
return _fn(...)
""".trimIndent()

        val body = bodyTemplate
            .replace("__KEY__", keyToLua(key))
            .replace("__B__", "\"" + toEscaped(enc) + "\"")
            .replace("__SALT__", salt.toString())
            .replace("__HASH__", hash.toString())
            .replace("__E_ERR__", luaQuote(encSecrets[0]))
            .replace("__K_ERR__", keyToLua(secrets[0].second))
            .replace("__E_LOADSTR__", luaQuote(encSecrets[1]))
            .replace("__K_LOADSTR__", keyToLua(secrets[1].second))
            .replace("__E_LOAD__", luaQuote(encSecrets[2]))
            .replace("__K_LOAD__", keyToLua(secrets[2].second))
            .replace("__E_TABLE__", luaQuote(encSecrets[3]))
            .replace("__K_TABLE__", keyToLua(secrets[3].second))
            .replace("__E_CONCAT__", luaQuote(encSecrets[4]))
            .replace("__K_CONCAT__", keyToLua(secrets[4].second))
            .replace("__E_TOSTRING__", luaQuote(encSecrets[5]))
            .replace("__K_TOSTRING__", keyToLua(secrets[5].second))

        val headerValue = customHeader?.takeIf { it.isNotBlank() } ?: DEFAULT_HEADER
        val headerConst = if (keepHeader) "local _INFO = ${luaQuote(headerValue)}\n" else ""
        val prefix = if (textWrapperComment) "-- [ E N C ] FILE LUA DA MA HOA (V5.1)\n" else ""
        val finalText = prefix + headerConst + body + "\n"

        return EncryptResult(finalText, hash, finalText.toByteArray(Charsets.UTF_8).size)
    }
}
