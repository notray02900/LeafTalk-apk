package com.leaftalk.app.data.repositories

import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import com.leaftalk.app.core.security.LeafIdGenerator
import com.leaftalk.app.data.models.AppThemeMode
import com.leaftalk.app.data.models.BlockedUser
import com.leaftalk.app.data.models.OnlineStatus
import com.leaftalk.app.data.models.SavedContact
import com.leaftalk.app.data.models.UserPrivateProfile
import com.leaftalk.app.data.models.UserPublicProfile
import com.leaftalk.app.data.remote.OperationType
import com.leaftalk.app.data.remote.handleFirestoreError
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.util.Locale

class UserRepository(
    private val db: FirebaseFirestore
) {
    private val auth get() = Firebase.auth

    private fun requireUserId(): String {
        return auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")
    }

    fun observePrivateProfile(userId: String): Flow<UserPrivateProfile?> = flow {
        val uid = requireUserId()
        check(uid == userId) { "Refusing cross-user profile observation" }
        val docRef = db.collection("users").document(uid)
        emitAll(
            docRef.snapshots()
                .map { snapshot ->
                    if (!snapshot.exists()) null
                    else snapshot.toObject(UserPrivateProfile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    if (auth.currentUser?.uid == uid) {
                        handleFirestoreError(firestoreError ?: error, OperationType.GET, docRef.path)
                    }
                    throw error
                }
        )
    }

    suspend fun getPublicProfile(targetUid: String): Result<UserPublicProfile?> {
        val path = "publicProfiles/$targetUid"
        return try {
            requireUserId()
            require(targetUid.isNotBlank()) { "Target UID must not be blank" }
            val snap = db.collection("publicProfiles").document(targetUid).get().await()
            val profile = if (snap.exists()) {
                snap.toObject(UserPublicProfile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            } else {
                null
            }
            Result.success(profile)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, path)
            Result.failure(e)
        }
    }

    suspend fun createProfileWithUniqueLeafId(
        userId: String,
        usernameInput: String,
        displayNameInput: String,
        bioInput: String,
        avatarUrlInput: String
    ): Result<UserPrivateProfile> {
        val username = LeafIdGenerator.normalizeUsername(usernameInput)
        val usernameLower = username.lowercase(Locale.US)
        val displayName = displayNameInput.trim()
        val bio = bioInput.trim()
        val avatarUrl = avatarUrlInput.trim().take(500)

        if (!LeafIdGenerator.isValidUsername(username)) {
            return Result.failure(IllegalArgumentException("Username must be 3–24 characters using letters, numbers, or underscores."))
        }
        if (!LeafIdGenerator.isValidDisplayName(displayName)) {
            return Result.failure(IllegalArgumentException("Display name must be 1–50 characters."))
        }
        if (!LeafIdGenerator.isValidBio(bio)) {
            return Result.failure(IllegalArgumentException("Bio must be 200 characters or fewer."))
        }

        val userPath = "users/$userId"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user mismatch" }

            var generatedLeafId = ""
            repeat(6) { attempt ->
                val candidateLeafId = LeafIdGenerator.generateCandidate()
                try {
                    db.runTransaction { tx ->
                        val leafRef = db.collection("leafIds").document(candidateLeafId)
                        val usernameRef = db.collection("usernames").document(usernameLower)
                        val privateRef = db.collection("users").document(uid)
                        val publicRef = db.collection("publicProfiles").document(uid)

                        val leafSnap = tx.get(leafRef)
                        if (leafSnap.exists()) {
                            throw LeafIdCollisionException()
                        }
                        val usernameSnap = tx.get(usernameRef)
                        if (usernameSnap.exists() && usernameSnap.getString("uid") != uid) {
                            throw IllegalArgumentException("Username @$username is already taken. Please choose another.")
                        }

                        val leafData = mapOf(
                            "uid" to uid,
                            "leafId" to candidateLeafId,
                            "createdAt" to FieldValue.serverTimestamp()
                        )
                        val usernameData = mapOf(
                            "uid" to uid,
                            "usernameLower" to usernameLower,
                            "leafId" to candidateLeafId,
                            "createdAt" to FieldValue.serverTimestamp()
                        )
                        val privateData = mapOf(
                            "uid" to uid,
                            "leafId" to candidateLeafId,
                            "username" to username,
                            "displayName" to displayName,
                            "avatarUrl" to avatarUrl,
                            "bio" to bio,
                            "allowCallsFromAnyone" to true,
                            "notificationsEnabled" to true,
                            "themeMode" to AppThemeMode.SYSTEM.name,
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                        val publicData = mapOf(
                            "uid" to uid,
                            "leafId" to candidateLeafId,
                            "username" to username,
                            "usernameLower" to usernameLower,
                            "displayName" to displayName,
                            "avatarUrl" to avatarUrl,
                            "bio" to bio,
                            "onlineStatus" to OnlineStatus.ONLINE.name,
                            "lastSeenAt" to FieldValue.serverTimestamp(),
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )

                        tx.set(leafRef, leafData)
                        if (!usernameSnap.exists()) {
                            tx.set(usernameRef, usernameData)
                        }
                        tx.set(privateRef, privateData)
                        tx.set(publicRef, publicData)
                        null
                    }.await()
                    generatedLeafId = candidateLeafId
                    return@repeat
                } catch (_: LeafIdCollisionException) {
                    if (attempt == 5) throw IllegalStateException("Could not allocate a unique LeafTalk ID. Please try again.")
                }
            }

            val createdSnap = db.collection("users").document(uid).get().await()
            val profile = createdSnap.toObject(UserPrivateProfile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                ?: UserPrivateProfile(
                    id = uid,
                    uid = uid,
                    leafId = generatedLeafId,
                    username = username,
                    displayName = displayName,
                    avatarUrl = avatarUrl,
                    bio = bio
                )
            Result.success(profile)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, userPath)
            Result.failure(e)
        }
    }

    suspend fun updateProfile(
        existing: UserPrivateProfile,
        newUsernameInput: String,
        newDisplayNameInput: String,
        newBioInput: String,
        newAvatarUrlInput: String
    ): Result<Unit> {
        val newUsername = LeafIdGenerator.normalizeUsername(newUsernameInput)
        val newUsernameLower = newUsername.lowercase(Locale.US)
        val oldUsernameLower = existing.username.lowercase(Locale.US)
        val newDisplayName = newDisplayNameInput.trim()
        val newBio = newBioInput.trim()
        val newAvatarUrl = newAvatarUrlInput.trim().take(500)

        if (!LeafIdGenerator.isValidUsername(newUsername)) {
            return Result.failure(IllegalArgumentException("Username must be 3–24 characters using letters, numbers, or underscores."))
        }
        if (!LeafIdGenerator.isValidDisplayName(newDisplayName)) {
            return Result.failure(IllegalArgumentException("Display name must be 1–50 characters."))
        }
        if (!LeafIdGenerator.isValidBio(newBio)) {
            return Result.failure(IllegalArgumentException("Bio must be 200 characters or fewer."))
        }

        val path = "users/${existing.uid}"
        return try {
            val uid = requireUserId()
            check(uid == existing.uid) { "Signed-in user mismatch" }

            db.runTransaction { tx ->
                val privateRef = db.collection("users").document(uid)
                val publicRef = db.collection("publicProfiles").document(uid)

                if (newUsernameLower != oldUsernameLower) {
                    val newUsernameRef = db.collection("usernames").document(newUsernameLower)
                    val newSnap = tx.get(newUsernameRef)
                    if (newSnap.exists() && newSnap.getString("uid") != uid) {
                        throw IllegalArgumentException("Username @$newUsername is already in use.")
                    }
                    if (!newSnap.exists()) {
                        tx.set(
                            newUsernameRef,
                            mapOf(
                                "uid" to uid,
                                "usernameLower" to newUsernameLower,
                                "leafId" to existing.leafId,
                                "createdAt" to FieldValue.serverTimestamp()
                            )
                        )
                    }
                    val oldUsernameRef = db.collection("usernames").document(oldUsernameLower)
                    val oldSnap = tx.get(oldUsernameRef)
                    if (oldSnap.exists() && oldSnap.getString("uid") == uid) {
                        tx.delete(oldUsernameRef)
                    }
                }

                tx.update(
                    privateRef,
                    mapOf(
                        "username" to newUsername,
                        "displayName" to newDisplayName,
                        "bio" to newBio,
                        "avatarUrl" to newAvatarUrl,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                tx.update(
                    publicRef,
                    mapOf(
                        "username" to newUsername,
                        "usernameLower" to newUsernameLower,
                        "displayName" to newDisplayName,
                        "bio" to newBio,
                        "avatarUrl" to newAvatarUrl,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                null
            }.await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun updatePreferences(
        userId: String,
        allowCallsFromAnyone: Boolean? = null,
        notificationsEnabled: Boolean? = null,
        themeMode: AppThemeMode? = null
    ): Result<Unit> {
        val path = "users/$userId"
        return try {
            val uid = requireUserId()
            check(uid == userId)
            val updates = mutableMapOf<String, Any>(
                "updatedAt" to FieldValue.serverTimestamp()
            )
            allowCallsFromAnyone?.let { updates["allowCallsFromAnyone"] = it }
            notificationsEnabled?.let { updates["notificationsEnabled"] = it }
            themeMode?.let { updates["themeMode"] = it.name }
            db.collection("users").document(uid).update(updates).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun updateOnlineStatus(userId: String, status: OnlineStatus): Result<Unit> {
        val path = "publicProfiles/$userId"
        return try {
            val uid = auth.currentUser?.uid ?: return Result.success(Unit)
            if (uid != userId) return Result.success(Unit)
            db.collection("publicProfiles").document(uid).update(
                mapOf(
                    "onlineStatus" to status.name,
                    "lastSeenAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun updateFcmToken(userId: String, token: String): Result<Unit> {
        val path = "users/$userId"
        return try {
            val uid = auth.currentUser?.uid ?: return Result.success(Unit)
            if (uid != userId || token.isBlank() || token.length > 512) return Result.success(Unit)
            db.collection("users").document(uid).update(
                mapOf(
                    "fcmToken" to token,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun findUserByQuery(rawQuery: String): Result<UserPublicProfile?> {
        val trimmed = rawQuery.trim()
        if (trimmed.isBlank()) return Result.success(null)

        return try {
            requireUserId()
            val normalizedLeafId = LeafIdGenerator.normalizeLeafId(trimmed)
            val targetUid: String? = if (LeafIdGenerator.isValidLeafId(normalizedLeafId)) {
                val leafSnap = db.collection("leafIds").document(normalizedLeafId).get().await()
                leafSnap.getString("uid")
            } else {
                val usernameKey = LeafIdGenerator.normalizeUsername(trimmed).lowercase(Locale.US)
                if (!LeafIdGenerator.isValidUsername(usernameKey)) {
                    null
                } else {
                    val userSnap = db.collection("usernames").document(usernameKey).get().await()
                    userSnap.getString("uid")
                }
            }

            if (targetUid.isNullOrBlank()) {
                Result.success(null)
            } else {
                getPublicProfile(targetUid)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, "publicProfiles")
            Result.failure(e)
        }
    }

    fun observeSavedContacts(userId: String): Flow<List<SavedContact>> = flow {
        val uid = requireUserId()
        check(uid == userId)
        val query = db.collection("users").document(uid).collection("contacts")
        emitAll(
            query.snapshots()
                .map { snapshot ->
                    snapshot.toObjects(SavedContact::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedBy { it.displayName.lowercase(Locale.US) }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    if (auth.currentUser?.uid == uid) {
                        handleFirestoreError(firestoreError ?: error, OperationType.LIST, "users/$uid/contacts")
                    }
                    throw error
                }
        )
    }

    suspend fun saveContact(userId: String, profile: UserPublicProfile): Result<Unit> {
        val path = "users/$userId/contacts/${profile.uid}"
        return try {
            val uid = requireUserId()
            check(uid == userId)
            require(profile.uid != uid) { "You cannot add yourself as a contact." }
            db.collection("users").document(uid)
                .collection("contacts").document(profile.uid)
                .set(
                    mapOf(
                        "uid" to profile.uid,
                        "leafId" to profile.leafId,
                        "username" to profile.username,
                        "displayName" to profile.displayName,
                        "avatarUrl" to profile.avatarUrl,
                        "createdAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun removeContact(userId: String, contactUid: String): Result<Unit> {
        val path = "users/$userId/contacts/$contactUid"
        return try {
            val uid = requireUserId()
            check(uid == userId)
            db.collection("users").document(uid)
                .collection("contacts").document(contactUid)
                .delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    fun observeBlockedUsers(userId: String): Flow<List<BlockedUser>> = flow {
        val uid = requireUserId()
        check(uid == userId)
        val query = db.collection("blockedUsers").whereEqualTo("blockerId", uid)
        emitAll(
            query.snapshots()
                .map { snapshot ->
                    snapshot.toObjects(BlockedUser::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    if (auth.currentUser?.uid == uid) {
                        handleFirestoreError(firestoreError ?: error, OperationType.LIST, "blockedUsers")
                    }
                    throw error
                }
        )
    }

    suspend fun blockUser(
        blockerId: String,
        targetUid: String,
        targetDisplayName: String,
        targetLeafId: String
    ): Result<Unit> {
        val docId = "${blockerId}_$targetUid"
        val path = "blockedUsers/$docId"
        return try {
            val uid = requireUserId()
            check(uid == blockerId)
            require(targetUid != uid) { "You cannot block yourself." }
            db.collection("blockedUsers").document(docId).set(
                mapOf(
                    "blockerId" to uid,
                    "blockedId" to targetUid,
                    "blockedDisplayName" to targetDisplayName.take(50).ifBlank { "LeafTalk User" },
                    "blockedLeafId" to targetLeafId,
                    "createdAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun unblockUser(blockerId: String, blockedUid: String): Result<Unit> {
        val docId = "${blockerId}_$blockedUid"
        val path = "blockedUsers/$docId"
        return try {
            val uid = requireUserId()
            check(uid == blockerId)
            db.collection("blockedUsers").document(docId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    suspend fun reportUser(
        reporterId: String,
        reportedUserId: String,
        reason: String,
        details: String
    ): Result<Unit> {
        val path = "reports"
        return try {
            val uid = requireUserId()
            check(uid == reporterId)
            val cleanReason = reason.trim().take(80)
            require(cleanReason.isNotEmpty()) { "Please select a report reason." }
            val payload = mapOf(
                "reporterId" to uid,
                "reportedUserId" to reportedUserId,
                "reason" to cleanReason,
                "details" to details.trim().take(500).ifEmpty { null },
                "createdAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null } as Map<String, Any>
            db.collection("reports").document().set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteUserAccountData(userId: String, leafId: String, username: String): Result<Unit> {
        val path = "users/$userId"
        return try {
            val uid = requireUserId()
            check(uid == userId)
            val batch = db.batch()
            if (leafId.isNotBlank()) {
                batch.delete(db.collection("leafIds").document(leafId))
            }
            if (username.isNotBlank()) {
                batch.delete(db.collection("usernames").document(username.lowercase(Locale.US)))
            }
            batch.delete(db.collection("publicProfiles").document(uid))
            batch.delete(db.collection("users").document(uid))
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    private class LeafIdCollisionException : Exception()
}
