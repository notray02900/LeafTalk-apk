package com.leaftalk.app.data.repositories

import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import com.leaftalk.app.data.models.CallSession
import com.leaftalk.app.data.models.CallStatus
import com.leaftalk.app.data.models.CallType
import com.leaftalk.app.data.models.IceCandidateRecord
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
import java.util.Date

class CallSignalingRepository(
    private val db: FirebaseFirestore
) {
    private val auth get() = Firebase.auth

    private fun requireUserId(): String {
        return auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google before accessing call signaling.")
    }

    suspend fun initiateCall(
        caller: UserPrivateProfile,
        receiver: UserPublicProfile,
        callType: CallType,
        sdpOffer: String? = null
    ): Result<String> {
        val docRef = db.collection("calls").document()
        val callId = docRef.id
        return try {
            val uid = requireUserId()
            check(uid == caller.uid)
            require(receiver.uid != uid) { "Cannot call your own LeafTalk ID." }

            val blockedCheck = db.collection("blockedUsers")
                .document("${uid}_${receiver.uid}")
                .get()
                .await()
            if (blockedCheck.exists()) {
                return Result.failure(IllegalStateException("Unblock ${receiver.displayName} before placing a call."))
            }

            val expiresAt = Timestamp(Date(System.currentTimeMillis() + 90_000L))
            val payload = mutableMapOf<String, Any>(
                "callerId" to uid,
                "receiverId" to receiver.uid,
                "participantIds" to listOf(uid, receiver.uid),
                "callerName" to caller.displayName.take(50),
                "callerLeafId" to caller.leafId,
                "callerAvatarUrl" to caller.avatarUrl.take(500),
                "receiverName" to receiver.displayName.take(50),
                "receiverLeafId" to receiver.leafId,
                "receiverAvatarUrl" to receiver.avatarUrl.take(500),
                "callType" to callType.name,
                "status" to CallStatus.RINGING.name,
                "durationSeconds" to 0L,
                "createdAt" to FieldValue.serverTimestamp(),
                "expiresAt" to expiresAt,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (!sdpOffer.isNullOrBlank()) {
                payload["sdpOffer"] = sdpOffer.take(32768)
            }

            docRef.set(payload).await()
            Result.success(callId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docRef.path)
            val msg = if (e is FirebaseFirestoreException && e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) {
                "Call could not be delivered. This user may have blocked calls from you."
            } else {
                e.localizedMessage ?: "Failed to start call"
            }
            Result.failure(IllegalStateException(msg, e))
        }
    }

    fun observeMyCallSessions(userId: String): Flow<List<CallSession>> = flow {
        val uid = requireUserId()
        check(uid == userId)
        val query = db.collection("calls").whereArrayContains("participantIds", uid)
        emitAll(
            query.snapshots()
                .map { snapshot ->
                    snapshot.toObjects(CallSession::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    if (auth.currentUser?.uid == uid) {
                        handleFirestoreError(firestoreError ?: error, OperationType.LIST, "calls")
                    }
                    throw error
                }
        )
    }

    fun observeCallSession(callId: String): Flow<CallSession?> = flow {
        val uid = requireUserId()
        val docRef = db.collection("calls").document(callId)
        emitAll(
            docRef.snapshots()
                .map { snap ->
                    if (!snap.exists()) null
                    else snap.toObject(CallSession::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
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

    suspend fun getCallSession(callId: String): Result<CallSession?> {
        val path = "calls/$callId"
        return try {
            requireUserId()
            val snap = db.collection("calls").document(callId).get().await()
            val session = if (snap.exists()) {
                snap.toObject(CallSession::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            } else null
            Result.success(session)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, path)
            Result.failure(e)
        }
    }

    suspend fun updateSdpOffer(callId: String, sdpOffer: String): Result<Unit> {
        val path = "calls/$callId"
        return try {
            requireUserId()
            db.collection("calls").document(callId).update(
                mapOf(
                    "sdpOffer" to sdpOffer.take(32768),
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

    suspend fun acceptCall(callId: String, sdpAnswer: String): Result<Unit> {
        val path = "calls/$callId"
        return try {
            requireUserId()
            db.collection("calls").document(callId).update(
                mapOf(
                    "status" to CallStatus.CONNECTING.name,
                    "sdpAnswer" to sdpAnswer.take(32768),
                    "acceptedAt" to FieldValue.serverTimestamp(),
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

    suspend fun updateCallStatus(
        callId: String,
        status: CallStatus,
        durationSeconds: Long = 0L
    ): Result<Unit> {
        val path = "calls/$callId"
        return try {
            requireUserId()
            val updates = mutableMapOf<String, Any>(
                "status" to status.name,
                "durationSeconds" to durationSeconds.coerceIn(0L, 86400L),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (status.isTerminal()) {
                updates["endedAt"] = FieldValue.serverTimestamp()
            }
            db.collection("calls").document(callId).update(updates).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Terminal lock or concurrent close is expected if peer already ended call
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun sendIceCandidate(
        callId: String,
        isCaller: Boolean,
        participantIds: List<String>,
        sdpMid: String,
        sdpMLineIndex: Int,
        candidate: String
    ): Result<Unit> {
        val subcollection = if (isCaller) "callerCandidates" else "receiverCandidates"
        val docRef = db.collection("calls").document(callId).collection(subcollection).document()
        return try {
            val uid = requireUserId()
            docRef.set(
                mapOf(
                    "participantIds" to participantIds,
                    "senderId" to uid,
                    "sdpMid" to sdpMid.take(64),
                    "sdpMLineIndex" to sdpMLineIndex.coerceIn(0, 32),
                    "candidate" to candidate.take(2048),
                    "createdAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docRef.path)
            Result.failure(e)
        }
    }

    fun observeRemoteCandidates(
        callId: String,
        listenToCallerCandidates: Boolean,
        currentUserId: String
    ): Flow<List<IceCandidateRecord>> = flow {
        val uid = requireUserId()
        check(uid == currentUserId)
        val subcollection = if (listenToCallerCandidates) "callerCandidates" else "receiverCandidates"
        val path = "calls/$callId/$subcollection"
        val query = db.collection("calls").document(callId)
            .collection(subcollection)
            .whereArrayContains("participantIds", uid)
        emitAll(
            query.snapshots()
                .map { snapshot ->
                    snapshot.toObjects(IceCandidateRecord::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    if (auth.currentUser?.uid == uid) {
                        handleFirestoreError(firestoreError ?: error, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun cleanupCallSignaling(callId: String, currentUserId: String) {
        try {
            val uid = auth.currentUser?.uid ?: return
            if (uid != currentUserId) return
            val batch = db.batch()
            val callerCands = db.collection("calls").document(callId)
                .collection("callerCandidates")
                .whereArrayContains("participantIds", uid)
                .get().await()
            callerCands.documents.forEach { batch.delete(it.reference) }

            val receiverCands = db.collection("calls").document(callId)
                .collection("receiverCandidates")
                .whereArrayContains("participantIds", uid)
                .get().await()
            receiverCands.documents.forEach { batch.delete(it.reference) }

            if (!callerCands.isEmpty || !receiverCands.isEmpty) {
                batch.commit().await()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Best-effort cleanup of signaling candidates
        }
    }
}
