package com.leaftalk.app.core.security

import java.security.SecureRandom

object LeafIdGenerator {
    private val random = SecureRandom()
    private val leafIdRegex = Regex("^LEAF-[0-9]{6}$")
    private val usernameRegex = Regex("^[a-zA-Z0-9_]{3,24}$")

    fun generateCandidate(): String {
        val number = 100_000 + random.nextInt(900_000)
        return "LEAF-$number"
    }

    fun isValidLeafId(input: String): Boolean = leafIdRegex.matches(input.trim().uppercase())

    fun normalizeLeafId(input: String): String {
        val cleaned = input.trim().uppercase()
        return if (cleaned.startsWith("LEAF-")) cleaned else if (cleaned.matches(Regex("^[0-9]{6}$"))) "LEAF-$cleaned" else cleaned
    }

    fun isValidUsername(username: String): Boolean = usernameRegex.matches(username.trim())

    fun normalizeUsername(username: String): String = username.trim().removePrefix("@").trim()

    fun isValidDisplayName(displayName: String): Boolean {
        val trimmed = displayName.trim()
        return trimmed.isNotEmpty() && trimmed.length <= 50
    }

    fun isValidBio(bio: String): Boolean = bio.trim().length <= 200
}
