/*
 * IMPORTANT: every test in this file uses SYNTHETIC embeddings (random vectors built to have chosen cosine similarities) and synthetic
 * landmarks. They verify the decision LOGIC around embeddings only. They are NOT evidence of real face-recognition accuracy:
 * the YuNet / SFace networks are never executed here and no real face image is used.
 */
package care

import care.core.*
import care.face.*
import org.junit.Assert.*
import org.junit.Test
import java.util.Random
import kotlin.math.sqrt

private const val DIM = 128

private fun unit(seed: Long): FloatArray { val r = Random(seed); return FaceMath.normalize(FloatArray(DIM) { r.nextGaussian().toFloat() }) }
/** A probe whose cosine similarity to [center] is roughly [cos]. */
private fun near(center: FloatArray, cos: Double, seed: Long): FloatArray {
    val r = Random(seed)
    val noise = FaceMath.normalize(FloatArray(DIM) { r.nextGaussian().toFloat() })
    // remove the component along center so the cosine is controlled
    val d = (0 until DIM).sumOf { (noise[it] * center[it]).toDouble() }.toFloat()
    val ortho = FaceMath.normalize(FloatArray(DIM) { noise[it] - d * center[it] })
    val s = sqrt(1 - cos * cos).toFloat()
    return FloatArray(DIM) { (cos * center[it] + s * ortho[it]).toFloat() }
}
private fun samplesOf(c: FloatArray, n: Int = 6) = List(n) { near(c, 0.88, 100L + it) }

private fun detection(x: Double, y: Double, w: Double, score: Double = 0.95, noseShift: Double = 0.0): FaceDetection {
    val h = w * 1.2
    val lm = doubleArrayOf(x + .3 * w, y + .38 * h, x + .7 * w, y + .38 * h, x + (.5 + noseShift) * w, y + .58 * h, x + .35 * w, y + .8 * h, x + .65 * w, y + .8 * h)
    return FaceDetection(x, y, w, h, lm, score)
}

private fun bankWith(vararg ids: Int): Pair<TemplateBank, Map<Int, FloatArray>> {
    val bank = TemplateBank(); val centers = HashMap<Int, FloatArray>()
    bank.syncConsent(ids.toSet())
    for (id in ids) { centers[id] = unit(1000L + id); assertTrue(bank.put(id, samplesOf(centers[id]!!), 90)) }
    return Pair(bank, centers)
}

class FaceMatchingTest {
    @Test fun correctPlayerIsMatched() {
        val (bank, c) = bankWith(1, 2, 3)
        for (id in listOf(1, 2, 3)) {
            val r = FaceMatcher.match(near(c[id]!!, 0.8, 7L + id), bank, setOf(1, 2, 3))
            assertEquals("ok", r.reason); assertEquals(id, r.playerId); assertTrue(r.score >= FaceConfig.ACCEPT)
        }
    }

    @Test fun unknownFaceIsNeverNamed() {
        val (bank, _) = bankWith(1, 2)
        val r = FaceMatcher.match(unit(424242), bank, setOf(1, 2))
        assertNull(r.playerId); assertEquals("below_threshold", r.reason)
    }

    @Test fun lowConfidenceBelowThresholdIsRejected() {
        val (bank, c) = bankWith(1, 2)
        val weak = near(c[1]!!, 0.25, 5)
        assertNull(FaceMatcher.match(weak, bank, setOf(1, 2)).playerId)
    }

    @Test fun ambiguousMatchBetweenTwoSimilarIdentitiesIsRejected() {
        val a = unit(1); val b = near(a, 0.92, 2)
        val bank = TemplateBank(); bank.syncConsent(setOf(1, 2))
        bank.put(1, samplesOf(a), 90); bank.put(2, samplesOf(b), 90)
        val mid = FaceMath.normalize(FloatArray(DIM) { a[it] + b[it] })
        val r = FaceMatcher.match(mid, bank, setOf(1, 2))
        assertNull(r.playerId); assertEquals("ambiguous", r.reason)
    }

    @Test fun onlyCandidatesAreConsideredSoBystandersAndSelfAreNotIdentified() {
        val (bank, c) = bankWith(1, 2)
        val probe = near(c[2]!!, 0.85, 9)
        assertEquals(2, FaceMatcher.match(probe, bank, setOf(1, 2)).playerId)
        assertNull("player 2 excluded (e.g. myself) => never named", FaceMatcher.match(probe, bank, setOf(1)).playerId)
        assertEquals("no_templates", FaceMatcher.match(probe, bank, emptySet()).reason)
    }

    @Test fun bankRefusesNonConsentedPlayersAndDeletionWipes() {
        val bank = TemplateBank(); bank.syncConsent(setOf(1))
        assertFalse("no consent => nothing stored", bank.put(2, samplesOf(unit(5)), 80))
        assertTrue(bank.put(1, samplesOf(unit(6)), 80)); assertTrue(bank.has(1)); assertEquals(6, bank.sampleCount(1))
        val ref = bank.snapshot()[1]!!.size
        bank.delete(1); assertFalse(bank.has(1)); assertNull(bank.qualityOf(1)); assertEquals(6, ref)
        bank.put(1, samplesOf(unit(6)), 80); bank.syncConsent(emptySet())
        assertTrue("withdrawn consent deletes templates", bank.isEmpty())
        bank.syncConsent(setOf(1, 2)); bank.put(1, samplesOf(unit(6)), 80); bank.put(2, samplesOf(unit(7)), 80)
        bank.clear(); assertTrue(bank.isEmpty())
    }

    @Test fun templateCodecRoundTripAndRejectsGarbage() {
        val t = mapOf(3 to samplesOf(unit(1), 4), 5 to samplesOf(unit(2), 6))
        val bytes = TemplateCodec.encode("ABCD", 12345L, t, mapOf(3 to 80, 5 to 90))
        val d = TemplateCodec.decode(bytes)!!
        assertEquals("ABCD", d.matchCode); assertEquals(12345L, d.createdMs); assertEquals(setOf(3, 5), d.templates.keys)
        assertArrayEquals(t[5]!![2], d.templates[5]!![2], 0f); assertEquals(90, d.quality[5])
        assertNull(TemplateCodec.decode(ByteArray(10))); assertNull(TemplateCodec.decode(bytes.copyOf(bytes.size / 2)))
    }

    @Test fun retentionPolicy() {
        assertTrue(FacePolicy.purgeWhenMatchEnds(FaceRetention.MATCH_END)); assertFalse(FacePolicy.purgeWhenMatchEnds(FaceRetention.SESSION))
        assertTrue(FacePolicy.PURGE_ON_LEAVE)
    }
}

class FaceTrackerTest {
    private class Rig(val bank: TemplateBank, val centers: Map<Int, FloatArray>, cand: Set<Int>) {
        val tracker = FaceTracker(bank) { cand }
        var t = 0L
        fun frame(dets: List<FaceDetection>, embs: List<FloatArray?>, step: Long = 400): List<FaceView> {
            t += step
            val req = tracker.begin(t, dets)
            val m = HashMap<Int, FloatArray>()
            for (r in req) embs[r.detIndex]?.let { m[r.trackId] = it }
            tracker.finish(t, m)
            return tracker.views(t, 480, 640, 500.0)
        }
    }

    @Test fun identityNeedsAgreeingVotesThenMediumThenHigh() {
        val (bank, c) = bankWith(1, 2); val rig = Rig(bank, c, setOf(1, 2))
        val d = listOf(detection(150.0, 200.0, 120.0)); var v = emptyList<FaceView>()
        v = rig.frame(d, listOf(near(c[1]!!, 0.85, 1))); assertNull(v[0].playerId); assertEquals(FaceState.UNKNOWN, v[0].state)
        v = rig.frame(d, listOf(near(c[1]!!, 0.85, 2))); assertNull(v[0].playerId)
        v = rig.frame(d, listOf(near(c[1]!!, 0.85, 3))); assertEquals(1, v[0].playerId); assertEquals(FaceState.MEDIUM, v[0].state)
        v = rig.frame(d, listOf(near(c[1]!!, 0.85, 4)), 1300); assertEquals(FaceState.HIGH, v[0].state)  // identified faces are re-verified every ~1.2 s
    }

    @Test fun unknownFaceStaysUnknownAndIsNeverNamed() {
        val (bank, c) = bankWith(1); val rig = Rig(bank, c, setOf(1))
        val d = listOf(detection(100.0, 100.0, 100.0)); var v = emptyList<FaceView>()
        for (i in 0 until 6) v = rig.frame(d, listOf(unit(900L + i)))
        assertNull(v[0].playerId); assertEquals(FaceState.UNKNOWN, v[0].state); assertFalse(v[0].hittable)
    }

    @Test fun identityIsDroppedWhenVotesDisagree() {
        val (bank, c) = bankWith(1, 2); val rig = Rig(bank, c, setOf(1, 2))
        val d = listOf(detection(150.0, 200.0, 120.0)); var v = emptyList<FaceView>()
        for (i in 0 until 4) v = rig.frame(d, listOf(near(c[1]!!, 0.85, i.toLong())), 1300)
        assertEquals(1, v[0].playerId)
        for (i in 0 until 2) v = rig.frame(d, listOf(unit(777L + i)), 1300)   // two misses: LOW (not targetable), identity not yet swapped
        assertEquals(FaceState.LOW, v[0].state); assertFalse(v[0].hittable)
        for (i in 0 until 3) v = rig.frame(d, listOf(unit(555L + i)), 1300)
        assertNull("window now mostly unknown => identity dropped", v[0].playerId)
    }

    @Test fun duplicateIdentityOnTwoFacesIsRejected() {
        val (bank, c) = bankWith(1, 2); val rig = Rig(bank, c, setOf(1, 2))
        val dets = listOf(detection(20.0, 100.0, 120.0), detection(300.0, 100.0, 120.0)); var v = emptyList<FaceView>()
        for (i in 0 until 6) v = rig.frame(dets, listOf(near(c[1]!!, 0.86, i.toLong()), near(c[1]!!, 0.85, 50L + i)))
        assertTrue("two similar claims on one identity => both rejected", v.all { it.playerId == null })
    }

    @Test fun clearlyBetterFaceKeepsTheIdentityAndTheOtherIsRejected() {
        val (bank, c) = bankWith(1, 2); val rig = Rig(bank, c, setOf(1, 2))
        val dets = listOf(detection(20.0, 100.0, 120.0), detection(300.0, 100.0, 120.0)); var v = emptyList<FaceView>()
        for (i in 0 until 8) v = rig.frame(dets, listOf(near(c[1]!!, 0.97, i.toLong()), near(c[1]!!, 0.62, 50L + i)))
        val named = v.filter { it.playerId == 1 }
        assertEquals(1, named.size); assertTrue(named[0].u < 0.5)
    }

    @Test fun twoDifferentPlayersAreIdentifiedSeparately() {
        val (bank, c) = bankWith(1, 2); val rig = Rig(bank, c, setOf(1, 2))
        val dets = listOf(detection(20.0, 100.0, 120.0), detection(300.0, 100.0, 120.0)); var v = emptyList<FaceView>()
        for (i in 0 until 5) v = rig.frame(dets, listOf(near(c[1]!!, 0.85, i.toLong()), near(c[2]!!, 0.85, 50L + i)))
        assertEquals(setOf(1, 2), v.mapNotNull { it.playerId }.toSet())
        assertEquals(1, v.first { it.u < 0.5 }.playerId); assertEquals(2, v.first { it.u > 0.5 }.playerId)
    }

    @Test fun faceLeavingBecomesLowThenLostThenExpires() {
        val (bank, c) = bankWith(1); val rig = Rig(bank, c, setOf(1))
        val d = listOf(detection(150.0, 200.0, 120.0)); var v = emptyList<FaceView>()
        for (i in 0 until 4) v = rig.frame(d, listOf(near(c[1]!!, 0.85, i.toLong())), 1300)
        assertEquals(FaceState.HIGH, v[0].state)
        v = rig.frame(emptyList(), emptyList(), 700); assertEquals(FaceState.LOW, v[0].state)
        v = rig.frame(emptyList(), emptyList(), 1800); assertEquals(FaceState.LOST, v[0].state)
        v = rig.frame(emptyList(), emptyList(), 3500); assertTrue(v.isEmpty())
    }

    @Test fun removedConsentImmediatelyUnnamesTheFace() {
        val (bank, c) = bankWith(1); var cand = setOf(1)
        val tr = FaceTracker(bank) { cand }; var t = 0L
        val d = listOf(detection(150.0, 200.0, 120.0))
        fun step(): List<FaceView> { t += 400; val req = tr.begin(t, d); tr.finish(t, req.associate { it.trackId to near(c[1]!!, 0.85, t) }); return tr.views(t, 480, 640, 500.0) }
        repeat(4) { step() }; assertEquals(1, tr.views(t, 480, 640, 500.0)[0].playerId)
        bank.syncConsent(emptySet()); cand = emptySet()
        assertNull(step()[0].playerId)
    }

    @Test fun embeddingsAreRateLimitedNotRunOnEveryFrame() {
        val (bank, c) = bankWith(1); val tr = FaceTracker(bank) { setOf(1) }
        val d = listOf(detection(150.0, 200.0, 120.0)); var requested = 0; var t = 0L
        for (i in 0 until 30) { t += 33; val req = tr.begin(t, d); requested += req.size; tr.finish(t, req.associate { it.trackId to near(c[1]!!, 0.85, i.toLong()) }) }
        assertTrue("30 frames (1 s) => only a few embeddings, got $requested", requested in 1..4)
        tr.loadFactor = 4.0
    }

    @Test fun smallOrLowScoreFacesAreNotEmbedded() {
        val (bank, _) = bankWith(1); val tr = FaceTracker(bank) { setOf(1) }
        assertTrue(tr.begin(500, listOf(detection(10.0, 10.0, 20.0))).isEmpty())
        assertTrue(tr.begin(1000, listOf(detection(10.0, 10.0, 120.0, score = 0.5))).isEmpty())
    }

    @Test fun faceDistanceIsFlaggedRoughAndUncertain() {
        val (bank, c) = bankWith(1); val tr = FaceTracker(bank) { setOf(1) }
        val v = tr.run { val r = begin(500, listOf(detection(100.0, 100.0, 75.0))); finish(500, emptyMap()); views(500, 480, 640, 600.0) }
        assertEquals(600.0 * 0.15 / 75.0, v[0].distM, 1e-9); assertEquals(v[0].distM * 0.30, v[0].sigmaM, 1e-9)
    }

    @Test fun recognisedFaceMapsToSamePlayerIdAsMarkerTargeting() {
        val fv = FaceView(1, 3, FaceState.HIGH, 0.8f, "ok", 0.5, 0.5, 0.2, 0.15, 100.0, 4.0, 1.2, Liveness.PASS, 50)
        val tv = FaceTargets.toTrackViews(listOf(fv), 480, 640)
        assertEquals(3, tv[0].markerId)               // face identity -> same player/marker id
        assertEquals(3, Targeting.pick(tv, 480, 640) { true }!!.markerId)
        assertNull("not hittable by the roster rule", Targeting.pick(tv, 480, 640) { false })
        val unknown = FaceView(2, null, FaceState.UNKNOWN, 0f, "below_threshold", 0.5, 0.5, 0.2, 0.15, 100.0, 4.0, 1.2, Liveness.UNCHECKED, 0)
        assertTrue(FaceTargets.toTrackViews(listOf(unknown), 480, 640).isEmpty())
        val spoof = FaceView(1, 3, FaceState.HIGH, 0.8f, "ok", 0.5, 0.5, 0.2, 0.15, 100.0, 4.0, 1.2, Liveness.SUSPECT, 50)
        assertFalse(spoof.hittable)
        assertNull("suspected spoof is downgraded and cannot be hit", Targeting.pick(FaceTargets.toTrackViews(listOf(spoof), 480, 640), 480, 640) { true })
    }
}

class FaceEnrollmentTest {
    private fun frontal(w: Double = 160.0, yaw: Double = 0.0, pitchShift: Double = 0.0) = detection(100.0, 100.0, w, noseShift = yaw).let {
        if (pitchShift == 0.0) it else { val lm = it.lm.copyOf(); lm[5] += pitchShift * it.h; FaceDetection(it.x, it.y, it.w, it.h, lm, it.score) }
    }

    @Test fun guidedEnrollmentSucceedsWithVariedPoses() {
        val c = unit(1); val s = EnrollmentSession(3); var seed = 0L
        val poses = listOf(frontal(), frontal(), frontal(yaw = -0.25), frontal(yaw = 0.25), frontal(pitchShift = -0.15), frontal(pitchShift = 0.15))
        for (d in poses) { val r = s.offer(near(c, 0.9, seed++), d); assertTrue(r.reason, r.accepted) }
        assertTrue(s.isComplete()); assertTrue(s.quality().label != QualityLabel.POOR); assertEquals(6, s.result().size)
        val bank = TemplateBank(); bank.syncConsent(setOf(3)); assertTrue(bank.put(3, s.result(), s.quality().score))
    }

    @Test fun incompleteEnrollmentStoresNothing() {
        val c = unit(1); val s = EnrollmentSession(3)
        s.offer(near(c, 0.9, 1), frontal()); s.offer(near(c, 0.9, 2), frontal())
        assertFalse(s.isComplete()); assertTrue(s.result().isEmpty()); assertEquals(QualityLabel.POOR, s.quality().label)
    }

    @Test fun differentPersonSmallFaceAndDuplicateFramesAreRejected() {
        val c = unit(1); val s = EnrollmentSession(3)
        assertTrue(s.offer(near(c, 0.9, 1), frontal()).accepted)
        assertEquals("different person in view", s.offer(unit(999), frontal()).reason)
        assertEquals("move closer", s.offer(near(c, 0.9, 2), frontal(w = 40.0)).reason)
        assertEquals("move or change expression", s.offer(near(c, 0.9, 1), frontal()).reason)
    }

    @Test fun retakeClearsEverything() {
        val c = unit(1); val s = EnrollmentSession(3); s.offer(near(c, 0.9, 1), frontal()); assertEquals(1, s.sampleCount)
        s.clear(); assertEquals(0, s.sampleCount); assertTrue(s.result().isEmpty()); assertEquals(Pose.FRONT, s.nextPose())
    }

    @Test fun poseClassification() {
        val f = FaceGeometry.from(frontal())!!
        assertTrue(Pose.FRONT in EnrollmentSession.classify(f))
        assertTrue(Pose.SCREEN_RIGHT in EnrollmentSession.classify(FaceGeometry.from(frontal(yaw = 0.25))!!))
        assertTrue(Pose.SCREEN_LEFT in EnrollmentSession.classify(FaceGeometry.from(frontal(yaw = -0.25))!!))
    }
}

class LivenessTest {
    private fun feed(g: LivenessGate, n: Int, stepMs: Long, geom: (Int) -> FaceDetection): Long {
        var t = 0L; for (i in 0 until n) { t += stepMs; FaceGeometry.from(geom(i))?.let { g.add(t, it, geom(i).h) } }; return t
    }

    @Test fun shortObservationIsUnchecked() { val g = LivenessGate(); val t = feed(g, 5, 100) { detection(0.0, 0.0, 100.0) }; assertEquals(Liveness.UNCHECKED, g.state(t)) }

    @Test fun frozenGeometryBecomesSuspect() {
        val g = LivenessGate(); val t = feed(g, 40, 80) { detection(0.0, 0.0, 100.0) }
        assertEquals(Liveness.SUSPECT, g.state(t))
    }

    @Test fun parallaxFromNoseMovementPasses() {
        val g = LivenessGate(); val t = feed(g, 40, 80) { detection(0.0, 0.0, 100.0, noseShift = if (it % 20 < 10) -0.12 else 0.12) }
        assertEquals(Liveness.PASS, g.state(t))
    }

    @Test fun flatPictureForeshorteningIsSuspect() {
        val g = LivenessGate()
        val t = feed(g, 40, 80) { i -> val w = 100.0 - (i % 20) * 1.2; detection(0.0, 0.0, w).let { d -> FaceDetection(d.x, d.y, 100.0, 120.0, d.lm, d.score) } }
        assertEquals(Liveness.SUSPECT, g.state(t))
    }
}

class IdentificationModeTest {
    private fun faceEngine(idMode: IdMode = IdMode.FACE): HostEngine {
        val e = HostEngine(MatchSettings(mode = MatchMode.SQUAD, idMode = idMode, scoreLimit = 99, respawnSec = 5), "ABCD")
        for (i in 0..2) e.join("token-$i-xxxxxxxx", "P$i", 0)
        return e
    }
    private fun consent(e: HostEngine, id: Int, v: Boolean) { e.handle(id, Message.of(Proto.LOBBY, "fconsent" to v), 0) }
    private fun fire(e: HostEngine, from: Int, seq: Long, now: Long, target: Int, d: Double, conf: Int = 3) =
        e.handle(from, Message.of(Proto.FIRE, "seq" to seq, "ts" to now, "slot" to 0, "target" to target, "d10" to (d * 10).toInt(), "conf" to conf), now).first { it.msg.type == Proto.ACK }.msg

    @Test fun markerModeIsTheDefaultAndSettingsRoundTrip() {
        assertEquals(IdMode.MARKER, MatchSettings().idMode)
        assertEquals(IdMode.MARKER, MatchSettings.from(Message.of("S", "mode" to "SQUAD")).idMode)   // old hosts omit the field
        val s = MatchSettings(idMode = IdMode.FACE, faceMaxRangeM = 9, retention = FaceRetention.SESSION)
        val r = MatchSettings.from(Message.decode(Message.of("S", *s.toFields()).encode())!!)
        assertEquals(IdMode.FACE, r.idMode); assertEquals(9, r.faceMaxRangeM); assertEquals(FaceRetention.SESSION, r.retention)
    }

    @Test fun consentOnlyInFaceModeAndRequiredToStart() {
        val m = faceEngine(IdMode.MARKER); consent(m, 1, true); assertFalse(m.players[1]!!.faceConsent)
        val e = faceEngine()
        assertEquals("need_face_consent", e.startMatch(0, false).error)
        for (i in 0..2) consent(e, i, true)
        assertNull(e.startMatch(0, false).error)
    }

    @Test fun consentIsSnapshotSyncedAndWithdrawableAnytime() {
        val e = faceEngine(); for (i in 0..2) consent(e, i, true)
        val mirror = ClientMirror { 0L }; mirror.myId = 0; mirror.apply(e.snapshot(0, 0))
        assertTrue(mirror.view!!.players.all { it.faceConsent })
        e.startMatch(0, false)
        consent(e, 2, false); assertFalse(e.players[2]!!.faceConsent)
        consent(e, 2, true); assertFalse("cannot (re)consent after the match started", e.players[2]!!.faceConsent)
    }

    @Test fun switchingModesInLobbyClearsConsent() {
        val e = faceEngine(); consent(e, 1, true); assertTrue(e.players[1]!!.faceConsent)
        e.updateSettings(e.settings.copy(idMode = IdMode.MARKER)); assertFalse(e.players[1]!!.faceConsent)
        e.updateSettings(e.settings.copy(idMode = IdMode.FACE)); assertFalse(e.players[1]!!.faceConsent)
    }

    @Test fun faceModeCapsRangeAndProtectsNonConsentedPlayers() {
        val e = faceEngine(); for (i in 0..2) consent(e, i, true); e.startMatch(0, false)
        var now = 5000L; e.tick(now)
        assertEquals("out_of_range", fire(e, 1, 1, now, 0, 20.0).str("why"))        // rifle range 80 m but face cap is 12 m
        now += 300; val ok = fire(e, 1, 2, now, 0, 10.0); assertTrue(ok.bool("hit"))
        consent(e, 2, false); now += 300
        assertEquals("not_consented", fire(e, 1, 3, now, 2, 5.0).str("why"))
        assertEquals(100, e.players[2]!!.hp)
    }

    @Test fun markerModeRangeRulesAreUnchanged() {
        val e = faceEngine(IdMode.MARKER); e.startMatch(0, false)
        val now = 5000L; e.tick(now)
        assertTrue(fire(e, 1, 1, now, 0, 20.0).bool("hit"))   // 20 m is fine in marker mode
    }
}
