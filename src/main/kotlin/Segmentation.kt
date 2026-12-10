import org.openrndr.math.Vector2
import kotlin.math.sqrt
import kotlin.random.Random

// --------------------------------------------------
// SYSTÈME 2 — SEGMENTATION
// "Comment l'œuvre est-elle découpée en morceaux de verre ?"
// --------------------------------------------------
//
// Prend une CompositionGuide (Système 1) et produit la liste des
// cellules (polygones) qui seront ensuite colorées (Système 3),
// bordées de plomb (Système 4) et éclairées (Système 5). Les
// découpes propres à une famille sont dans son fichier (CroixRayonnante.kt,
// Ange.kt, Shapedcross.kt, Rosace.kt…) ; ce fichier garde l'interface et
// les outils de rayons communs (créés pour le Sunburst, retiré le
// 10 déc. 2026, et repris par la croix rayonnante, l'ange et les croix
// dessinées).

interface SegmentationSystem {
    fun segment(
        guide: CompositionGuide,
        width: Double,
        height: Double,
        random: Random
    ): List<List<Vector2>>
}

/**
 * Découpe un polygone quelconque aux limites rectangulaires du
 * canevas, en appliquant quatre fois clipPolygon() (Geometrie.kt,
 * découpe par demi-plan).
 */
fun clipToCanvas(
    polygon: List<Vector2>,
    width: Double,
    height: Double
): List<Vector2> {

    var result = clipPolygon(polygon, Vector2(0.0, 0.0), -1.0, 0.0)   // x >= 0
    if (result.isEmpty()) return result

    result = clipPolygon(result, Vector2(width, 0.0), 1.0, 0.0)       // x <= width
    if (result.isEmpty()) return result

    result = clipPolygon(result, Vector2(0.0, 0.0), 0.0, -1.0)        // y >= 0
    if (result.isEmpty()) return result

    result = clipPolygon(result, Vector2(0.0, height), 0.0, 1.0)      // y <= height

    return result
}

/**
 * Limites angulaires (0 à 2π) de largeur irrégulière entre rayons.
 *
 * Défaut corrigé : la version initiale tirait des poids aléatoires
 * indépendants et les normalisait — rien n'empêchait deux limites de
 * finir très proches l'une de l'autre, créant un rayon quasi nul.
 * Cette version part d'un partage égal (2π / numberOfRays) et
 * n'applique qu'un jitter LOCAL et BORNÉ autour de chaque position de
 * base, garantissant mathématiquement qu'aucun rayon ne descend sous
 * (1 - irregularity) fois la largeur moyenne — même principe que
 * generateRayRadii ci-dessous (voir sa note pour l'historique complet
 * du défaut et sa mesure).
 */
fun generateRayAngleBoundaries(
    numberOfRays: Int,
    irregularity: Double,
    random: Random
): List<Double> {

    val equalShare = (2.0 * Math.PI) / numberOfRays

    // Bornée à 0.9 par sécurité : à 1.0, le jitter pourrait en théorie
    // ramener deux limites au même point (largeur nulle).
    val boundedIrregularity = irregularity.coerceIn(0.0, 0.9)
    val jitterRange = equalShare * boundedIrregularity / 2.0

    val boundaries = mutableListOf(0.0)

    for (i in 1 until numberOfRays) {
        val baseline = i * equalShare
        val jitter = random.nextDouble(-jitterRange, jitterRange)
        boundaries.add(baseline + jitter)
    }

    // Fermeture exacte du cercle (voir la note sur ce même sujet dans
    // RadialSegmentationSystem : ne jamais laisser une accumulation en
    // virgule flottante remplacer 2π directement).
    boundaries.add(2.0 * Math.PI)

    return boundaries
}

/**
 * Rayons de coupure croissants et irréguliers, propres à UN rayon.
 *
 * Défaut constaté à l'usage (signalé par Astrea, mesuré avant
 * correctif) : la version initiale tirait chaque coupure de façon
 * complètement libre (random.nextDouble(0.15, 1.0), triée) — rien
 * n'empêchait deux coupures consécutives d'être tirées très proches
 * l'une de l'autre, créant un segment radial minuscule dont le
 * remplissage coloré devient invisible sous l'épaisseur du plomb (vu
 * à l'écran comme un trait anormalement épais entre deux autres
 * cellules, alors que c'est en fait une cellule à part entière, juste
 * trop fine pour qu'on voie autre chose que ses deux bords). Mesuré
 * sur 2000 tirages avec l'ancienne méthode : segments jusqu'à 0.11px,
 * 5.8% des segments sous 15px (moins de 3× la largeur du plomb).
 *
 * Corrigé avec le même principe que generateRayAngleBoundaries
 * ci-dessus : partage égal de l'espace total en `divisions` parts,
 * puis jitter local borné autour de chaque coupure interne — garantit
 * un segment minimal de (minSegmentRatio × part égale). Revalidé sur
 * 2000 tirages après correctif : plus aucun segment sous 30px.
 */
fun generateRayRadii(
    coreRadius: Double,
    maxRadius: Double,
    minDivisions: Int,
    maxDivisions: Int,
    random: Random,
    minSegmentRatio: Double = 0.45
): List<Double> {

    val divisions = random.nextInt(minDivisions, maxDivisions + 1)

    val totalSpan = maxRadius - coreRadius
    val equalShare = totalSpan / divisions

    val jitterRange = equalShare * (1.0 - minSegmentRatio.coerceIn(0.0, 0.9)) / 2.0

    val radii = mutableListOf(coreRadius)

    for (i in 1 until divisions) {
        val baseline = coreRadius + i * equalShare
        val jitter = random.nextDouble(-jitterRange, jitterRange)
        radii.add(baseline + jitter)
    }

    radii.add(maxRadius)

    return radii
}

/** Distance angulaire entre deux angles en degrés, gérant le passage 0°/360°. */
fun angularDistanceDegrees(a: Double, b: Double): Double {
    var diff = (a - b) % 360.0
    if (diff > 180.0) diff -= 360.0
    if (diff < -180.0) diff += 360.0
    return kotlin.math.abs(diff)
}