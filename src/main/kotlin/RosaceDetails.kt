import org.locationtech.jts.geom.Coordinate
import org.locationtech.jts.geom.Geometry
import org.locationtech.jts.geom.GeometryFactory
import org.locationtech.jts.geom.LineString
import org.locationtech.jts.geom.Polygon
import org.locationtech.jts.operation.union.UnaryUnionOp
import org.openrndr.color.ColorRGBa
import org.openrndr.draw.Drawer
import org.openrndr.draw.LineCap
import org.openrndr.draw.isolated
import org.openrndr.math.Vector2
import org.openrndr.shape.Segment2D
import org.openrndr.shape.ShapeContour
import java.util.IdentityHashMap
import kotlin.math.roundToLong

// --------------------------------------------------
// DÉTAILS D'ATELIER DES ROSACES (phase 22)
// --------------------------------------------------
//
// Un détail qui ne relève ni du verre ni des couleurs : les soudures aux
// croisements des plombs (petits nœuds noirs mats, légèrement plus larges
// que le plomb, sans aucun reflet). (La grisaille peinte sur les pétales,
// essayée en phase 22 et écartée, a été retirée le 10 déc. 2026.)
// Aucun tirage aléatoire : l'ordre des tirages de renderVitrail() ne
// change pas. null dans VitrailConfig = rendu actuel.

/** Soudures aux croisements des plombs. */
data class LeadJoints(
    /** Diamètre du nœud par rapport à la largeur du plomb le plus large qui
     *  arrive au croisement (1,0 = aucune surépaisseur). */
    val sizeFactor: Double = 1.3,
    /** Soudures aussi sur le pourtour (jonctions avec le plomb extérieur).
     *  Phase 22 bis : false (elles formaient une rangée de perles). */
    val onRim: Boolean = true,
    /** Pas de soudure là où un plomb épais s'arrête sur un plomb plus fin
     *  (bords de la croix sur le cercle de l'hostie) : calibrée sur le plomb
     *  épais, elle débordait dans la pièce voisine. Phase 24 ter. */
    val skipThinEnds: Boolean = false
)

class JointPoint(val p: Vector2, val width: Double)
private val jointCache = IdentityHashMap<List<List<Vector2>>, MutableMap<Triple<Double, Double, Boolean>, List<JointPoint>>>()

/**
 * Soudures : un nœud à chaque sommet partagé par au moins trois pièces
 * (croisement ou jonction en T), et à chaque sommet partagé par deux pièces
 * sur le pourtour (jonction avec le plomb extérieur). Taille : celle du plomb
 * le plus large qui passe par ce point (plombs épais de la rosace, plomb
 * extérieur, sinon plomb fin), multipliée par sizeFactor.
 */
fun drawRosaceLeadJoints(drawer: Drawer, guide: RosaceGuide, cells: List<List<Vector2>>, offset: Vector2,
                         color: ColorRGBa, leadWidth: Double, fineWidth: Double, joints: LeadJoints) {
    val all = rosaceJointPoints(guide, cells, offset, leadWidth, fineWidth, joints.onRim)
    val points = if (!joints.skipThinEnds) all else {
        val thin = rosaceThinLeadEnds(guide, offset, leadWidth)
        all.filter { j -> thin.none { (it - j.p).length < 0.6 * leadWidth } }
    }
    drawer.isolated {
        drawer.shadeStyle = null
        drawer.stroke = null
        drawer.fill = color
        for (j in points) drawer.circle(j.p, 0.5 * j.width * joints.sizeFactor)
    }
}

/** Croisements des plombs et largeur du plomb le plus large en chacun. */
fun rosaceJointPoints(guide: RosaceGuide, cells: List<List<Vector2>>, offset: Vector2,
                      leadWidth: Double, fineWidth: Double, onRim: Boolean = true): List<JointPoint> =
    synchronized(jointCache) {
        jointCache.getOrPut(cells) { mutableMapOf() }.getOrPut(Triple(leadWidth, fineWidth, onRim)) {
            val eps = 0.5
            fun key(v: Vector2) = Pair((v.x / eps).roundToLong(), (v.y / eps).roundToLong())
            val owners = HashMap<Pair<Long, Long>, MutableSet<Int>>()
            val pos = HashMap<Pair<Long, Long>, Vector2>()
            cells.forEachIndexed { i, c -> for (v in c) { val k = key(v); owners.getOrPut(k) { mutableSetOf() }.add(i); pos.putIfAbsent(k, v) } }
            val center = Vector2(guide.center.x + offset.x, guide.center.y + offset.y)
            val rMax = cells.flatten().maxOf { (it - center).length }
            val lines = guide.leadLines.filter { it.points.size > 1 && it.factor > 0 }.map { ln ->
                ln.points.map { Vector2(it.x + offset.x, it.y + offset.y) }.let { if (ln.closed) it + it[0] else it } to ln.factor
            }
            fun distToLine(p: Vector2, pts: List<Vector2>): Double {
                var best = Double.MAX_VALUE
                for (k in 0 until pts.size - 1) {
                    val a = pts[k]; val b = pts[k + 1]; val ab = b - a
                    val t = if (ab.squaredLength < 1e-12) 0.0 else ((p - a).dot(ab) / ab.squaredLength).coerceIn(0.0, 1.0)
                    best = minOf(best, (a + ab * t - p).length)
                }
                return best
            }
            owners.mapNotNull { (k, set) ->
                val p = pos[k]!!
                val rim = (p - center).length > rMax - 2.0
                if (rim && !onRim) return@mapNotNull null
                if (set.size < 3 && !(rim && set.size >= 2)) return@mapNotNull null
                var w = fineWidth
                if (rim) w = maxOf(w, leadWidth)
                for ((pts, f) in lines) if (leadWidth * f > w && distToLine(p, pts) < leadWidth * 0.6) w = leadWidth * f
                JointPoint(p, w)
            }
        }
    }