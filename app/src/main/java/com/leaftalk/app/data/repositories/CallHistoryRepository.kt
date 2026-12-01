package com.leaftalk.app.data.repositories

import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import com.leaftalk.app.data.models.CallDirection
import com.leaftalk.app.data.models.CallHistoryRecord
import com.leaftalk.app.data.models.CallOutcome
import com.leaftalk.app.data.models.CallType
import com.leaftalk.app.data.remote.OperationType
import com.leaftalk.app.data.remote.handleFirestoreError
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

class CallHistoryRepository(
    private val db: FirebaseFirestore
) {
    private val auth get() = Firebase.auth

    private fun requireUserId(): String {
        return auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in before reading call history.")
    }

    fun observeCallHistory(userId: String): Flow<List<CallHistoryRecord>> = flow {
        val uid = requireUserId()
        check(uid == userId)
        val query = db.collection("callHistory").whereEqualTo("userId", uid)
        emitAll(
            query.snapshots()
                .map { snapshot ->
                    snapshot.toObjects(CallHistoryRecord::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.timestamp ?: Timestamp(0, 0) }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    if (auth.currentUser?.uid == uid) {
                        handleFirestoreError(firestoreError ?: error, OperationType.LIST, "callHistory")
                    }
                    throw error
                }
        )
    }

    suspend fun recordCallHistory(
        userId: String,
        callId: String,
        otherUserId: String,
        otherDisplayName: String,
        otherLeafId: String,
        otherAvatarUrl: String,
        direction: CallDirection,
        callType: CallType,
        outcome: CallOutcome,
        durationSeconds: Long
    ): Result<Unit> {
        val docId = "${userId}_$callId"
        val path = "callHistory/$docId"
        return try {
            val uid = requireUserId()
            check(uid == userId)
            val docRef = db.collection("callHistory").document(docId)
            val existing = docRef.get().await()
            if (existing.exists()) {
                return Result.success(Unit)
            }
            val payload = mapOf(
                "userId" to uid,
                "callId" to callId,
                "otherUserId" to otherUserId,
                "otherDisplayName" to otherDisplayName.take(50).ifBlank { "LeafTalk User" },
                "otherLeafId" to otherLeafId,
                "otherAvatarUrl" to otherAvatarUrl.take(500).ifEmpty { null },
                "direction" to direction.name,
                "callType" to callType.name,
                "outcome" to outcome.name,
                "duration" to durationSeconds.coerceIn(0L, 86400L),
                "timestamp" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null } as Map<String, Any>
            docRef.set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteCallHistoryRecord(userId: String, recordId: String): Result<Unit> {
        val path = "callHistory/$recordId"
        return try {
            val uid = requireUserId()
            check(uid == userId)
            db.collection("callHistory").document(recordId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }
}
