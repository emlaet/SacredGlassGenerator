import org.locationtech.jts.geom.Coordinate
import org.locationtech.jts.geom.Geometry
import org.locationtech.jts.geom.GeometryCollection
import org.locationtech.jts.geom.GeometryFactory
import org.locationtech.jts.geom.LineString
import org.locationtech.jts.geom.Polygon
import org.locationtech.jts.geom.util.AffineTransformation
import org.locationtech.jts.operation.overlayng.OverlayNG
import org.locationtech.jts.operation.overlayng.OverlayNGRobust
import org.locationtech.jts.operation.polygonize.Polygonizer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.random.Random

// --------------------------------------------------
// ROSACES B1, B2 ET C2 (dessins de la collection)
// --------------------------------------------------
//
// Deux familles de composition, chacune avec sa propre logique (règle 7),
// portées du prototype Python (claude/prototype_rosace_trois_styles.py) :
//
// - B « orientale » (B1 amandes, B2 étoile) : remplage en pierre fait de
//   courbes ; motif central propre à chaque dessin (AlmondMotif,
//   StarMotif), médaillon ; couronne de 24 lancettes à tête en accolade
//   (une traverse droite + une traverse en arc), petits points dorés au
//   bord.
// - C2 « Croix fleurie » (calice doré) : pas de pierre, tout en verre ;
//   croix évasée, quatre pétales sur les diagonales (buildCrossFlower).
//
// Le dessin A (médiéval) est dans Rosace.kt. Les dessins non retenus (B
// curviligne d'origine à soufflets, B2 à médaillon quadrilobe, B3 anneaux
// et entrelacs, C « dalle », C contemporaine, C « arcades », C2 version B
// « or discret », E Art nouveau) ont été retirés le 10 déc. 2026
// (historique Git).
//
// Couleurs : une RosacePalette (VitrailConfig.rosacePalette, Rosace.kt) ;
// chaque pièce porte son RÔLE (out0, mid1, cen0, gold…), la couleur en
// découle. Aucun tirage aléatoire.
//
// Plombs hiérarchisés, comme dans le prototype : les plombs entre les pièces
// sont les FINS (0,6 × la largeur de la recette) ; par-dessus, les plombs
// secondaires et de structure (B : 1,6 × autour de chaque ouverture de la
// pierre ; C2 : voir buildCrossFlower).
//
// Différences avec le prototype :
// - les pièces « à trous » (une pièce qui en entoure d'autres) n'existent
//   pas dans le générateur : elles sont recoupées par un rayon passant par
//   chaque trou, ce qui garde la symétrie ;
// - le dessin C2 est agrandi de 0,965 à 1 : le verre va jusqu'au contour
//   extérieur (dans le prototype, un mince anneau vide restait autour).
//
// Réglés pour 12 rotations (les dessins validés) ; d'autres nombres sont
// possibles mais n'ont pas été évalués. C2 : quatre axes, le nombre de
// rotations n'intervient pas.

/** Rosace B « orientale » (brief du 2 nov. 2026) : la périphérie de B, avec
 *  un motif central. variant : ORIENTAL_ALMONDS (B1, amandes) ou
 *  ORIENTAL_STAR (B2, étoile entrelacée, médaillon en étoile). */
data class OrientalRosaceCompositionSystem(
    val variant: StyledRosace.Style = StyledRosace.Style.ORIENTAL_ALMONDS,
    val rotations: Int = 12,
    val sizeRatio: Double = 0.96,
    val orientationDegrees: Double = -90.0
) : CompositionSystem {
    override fun generate(width: Double, height: Double, targetRegions: Int, random: Random): CompositionGuide =
        StyledRosace.of(variant, rotations).place(width, height, sizeRatio, orientationDegrees)
}

/** Rosace C2 « Croix fleurie » (briefs du 17 nov. 2026) : croix évasée et
 *  quatre pétales en amande sur les diagonales, version A « calice » (la
 *  couronne dorée remonte dans la base des pétales). Quatre axes : le
 *  nombre de rotations n'intervient pas. (Le paramètre calyx et la version
 *  B « or discret » ont été retirés le 10 déc. 2026.) */
data class CrossFlowerRosaceCompositionSystem(
    val sizeRatio: Double = 0.96,
    val orientationDegrees: Double = -90.0,
    /** Silhouette de la croix : CrossFlowerShape.C2 = la croix de
     *  référence. Les pièces du fond voisines s'ajustent. */
    val crossShape: CrossFlowerShape = CrossFlowerShape.C2
) : CompositionSystem {
    override fun generate(width: Double, height: Double, targetRegions: Int, random: Random): CompositionGuide =
        StyledRosace.of(StyledRosace.Style.CROSS_FLOWER_CALYX, 12, crossShape)
            .place(width, height, sizeRatio, orientationDegrees)
}

/**
 * Silhouette de la croix de C2 « Croix fleurie » : demi-largeur du bras au
 * bord de l'hostie (hw0) et à l'extrémité (hw1), en unités du rayon, et
 * courbe de l'évasement entre les deux (exposant : 1,6 = évasement surtout
 * vers l'extrémité ; 1,0 = évasement régulier).
 */
data class CrossFlowerShape(val hw0: Double, val hw1: Double, val flareExponent: Double) {
    companion object {
        /** Croix de référence de C2 (dessin validé le 17 nov. 2026). */
        val C2 = CrossFlowerShape(0.045, 0.135, 1.6)
    }
}

// ================================================================ outils (JTS)

private val SGF = GeometryFactory()

private fun sPolar(r: Double, a: Double) = Coordinate(r * cos(a), r * sin(a))
private fun sLine(cs: List<Coordinate>): LineString = SGF.createLineString(cs.toTypedArray())
private fun sPoint(c: Coordinate) = SGF.createPoint(c)
private fun sRound(x: Double): Long = Math.rint(x).toLong()   // arrondi « à la Python »
private fun sUnion(gs: List<Geometry>): Geometry = OverlayNGRobust.union(gs)
private fun sInter(a: Geometry, b: Geometry): Geometry = OverlayNGRobust.overlay(a, b, OverlayNG.INTERSECTION)
private fun sDiff(a: Geometry, b: Geometry): Geometry = OverlayNGRobust.overlay(a, b, OverlayNG.DIFFERENCE)
private fun sRotate(g: Geometry, a: Double): Geometry = AffineTransformation.rotationInstance(a).transform(g)

private fun sPolygons(g: Geometry): List<Polygon> = when (g) {
    is Polygon -> if (g.isEmpty) emptyList() else listOf(g)
    is GeometryCollection -> (0 until g.numGeometries).flatMap { sPolygons(g.getGeometryN(it)) }
    else -> emptyList()
}

private fun sLineStrings(g: Geometry): List<LineString> = when (g) {
    is LineString -> if (g.isEmpty) emptyList() else listOf(g)
    is GeometryCollection -> (0 until g.numGeometries).flatMap { sLineStrings(g.getGeometryN(it)) }
    else -> emptyList()
}

/** Cercle (polyligne fermée), n sommets arrondi au multiple de 48. */
private fun sCirc(c: Coordinate, r: Double, n: Int): LineString {
    val nn = 48 * maxOf(1L, sRound(n / 48.0)).toInt()
    val pts = (0 until nn).map { k -> Coordinate(c.x + r * cos(2 * PI * k / nn), c.y + r * sin(2 * PI * k / nn)) }
    return sLine(pts + pts[0])
}

/** Courbe de Bézier cubique échantillonnée (n + 1 points). */
private fun sBez(p0: Coordinate, p1: Coordinate, p2: Coordinate, p3: Coordinate, n: Int = 48): List<Coordinate> =
    (0..n).map { k ->
        val t = k.toDouble() / n
        val u = 1 - t
        Coordinate(
            u * u * u * p0.x + 3 * u * u * t * p1.x + 3 * u * t * t * p2.x + t * t * t * p3.x,
            u * u * u * p0.y + 3 * u * u * t * p1.y + 3 * u * t * t * p2.y + t * t * t * p3.y
        )
    }

/** Contour d'un polylobe inscrit dans un cercle de rayon r. */
private fun sFoil(c: Coordinate, r: Double, lobes: Int, a0: Double, cusp: Double = 0.62): LineString {
    val rho = r * (1 - cusp) * 1.15
    val d = r - rho
    val parts = mutableListOf<Geometry>(sPoint(c).buffer(r * cusp * 0.95, 48))
    for (k in 0 until lobes) {
        val a = a0 + 2 * PI * k / lobes
        parts.add(sPoint(Coordinate(c.x + d * cos(a), c.y + d * sin(a))).buffer(rho, 48))
    }
    val shape = sPolygons(sUnion(parts)).maxByOrNull { it.area }!!
    return sLine(shape.exteriorRing.coordinates.toList())
}

/** Découpe un polygone par des lignes (les pièces voisines partagent exactement leurs arêtes). */
private fun sSplit(poly: Polygon, lines: List<LineString>): List<Polygon> {
    val pb = poly.buffer(1e-9)
    val ls = mutableListOf<Geometry>()
    for (ln in lines) {
        val x = sInter(ln, pb)
        if (!x.isEmpty) ls.addAll(sLineStrings(x))
    }
    if (ls.isEmpty()) return listOf(poly)
    val rings = mutableListOf<Geometry>(sLine(poly.exteriorRing.coordinates.toList()))
    for (i in 0 until poly.numInteriorRing) rings.add(sLine(poly.getInteriorRingN(i).coordinates.toList()))
    val pz = Polygonizer()
    pz.add(sUnion(rings + ls))
    val big = poly.buffer(1e-7)
    val parts = pz.polygons.map { it as Polygon }.filter { it.area > 1e-6 && big.contains(it.interiorPoint) }
    return parts.ifEmpty { listOf(poly) }
}

/** Prolonge une ligne ouverte de eps à ses deux bouts : posée sur une autre
 *  ligne, elle la croise franchement (pas d'interstice dû aux arrondis). */
private fun sExtend(ln: LineString, eps: Double = 0.004): LineString {
    if (ln.isClosed) return ln
    val c = ln.coordinates.toList()
    fun ext(a: Coordinate, b: Coordinate): Coordinate {
        val dx = a.x - b.x
        val dy = a.y - b.y
        val d = hypot(dx, dy).takeIf { it > 0 } ?: 1.0
        return Coordinate(a.x + dx / d * eps, a.y + dy / d * eps)
    }
    return sLine(listOf(ext(c[0], c[1])) + c + listOf(ext(c[c.size - 1], c[c.size - 2])))
}

/** Découpe le disque de rayon r par toutes les lignes (dessins C). */
private fun sArrangement(lines: List<LineString>, r: Double = 0.965): List<Polygon> {
    val disc = sPoint(Coordinate(0.0, 0.0)).buffer(r, 720)
    val db = disc.buffer(1e-9)
    val all = lines.map { sInter(sExtend(it), db) } + listOf(sLine((disc as Polygon).exteriorRing.coordinates.toList()))
    val pz = Polygonizer()
    pz.add(sUnion(all))
    val inside = disc.buffer(1e-6)
    return pz.polygons.map { it as Polygon }.filter { it.area > 2e-6 && inside.contains(it.interiorPoint) }
}

/**
 * Pièces sans trou : chaque pièce qui en entoure d'autres est recoupée par
 * des rayons (depuis le centre) passant par ses trous — découpe symétrique.
 * Un trou centré (une couronne autour du centre) est recoupé par des rayons
 * aux angles centredRays (les axes de la rosace). S'il reste un trou (cas
 * non prévu), coupe horizontale de secours.
 */
private fun sWithoutHoles(p: Polygon, centredRays: List<Double>): List<Polygon> {
    if (p.numInteriorRing == 0) return listOf(p)
    fun ray(a: Double) = sLine(listOf(Coordinate(0.0, 0.0), sPolar(1.2, a)))
    val rays = (0 until p.numInteriorRing).mapNotNull { i ->
        val c = p.getInteriorRingN(i).centroid.coordinate
        if (hypot(c.x, c.y) < 1e-3) null else ray(atan2(c.y, c.x))
    }
    // 1. rayons passant par les trous ; 2. s'il reste une couronne autour du
    // centre, rayons sur les axes ; 3. coupe horizontale de secours
    val parts = (if (rays.isEmpty()) listOf(p) else sSplit(p, rays))
        .flatMap { q -> if (q.numInteriorRing == 0) listOf(q) else sSplit(q, centredRays.map { ray(it) }) }
    return parts.flatMap { q ->
        if (q.numInteriorRing == 0) listOf(q) else {
            val hc = q.getInteriorRingN(0).centroid.coordinate
            val env = q.envelopeInternal
            sSplit(q, listOf(sLine(listOf(Coordinate(env.minX - 1, hc.y), Coordinate(env.maxX + 1, hc.y)))))
        }
    }
}

// ================================================================ géométrie

/**
 * Une rosace B ou C, en unités (rayon 1) : pièces, rôle de couleur de
 * chaque pièce, plombs épais. Calculée une fois par style et par nombre de
 * rotations (voir of()).
 */
class StyledRosace private constructor(val style: Style, val rotations: Int,
                                       /** Silhouette de la croix (dessins C2 seulement ; ignorée ailleurs). */
                                       val crossShape: CrossFlowerShape = CrossFlowerShape.C2) {

    enum class Style {
        /** B1, orientale : amandes à double contour. */
        ORIENTAL_ALMONDS,
        /** B2, orientale : étoile entrelacée, médaillon en étoile rayonnante. */
        ORIENTAL_STAR,
        /** C2 « Croix fleurie », version A : calice doré. */
        CROSS_FLOWER_CALYX
    }

    /** Pierre sous le verre : les dessins B. */
    private val stoneStyles = setOf(Style.ORIENTAL_ALMONDS, Style.ORIENTAL_STAR)

    class Lead(val coords: List<Coordinate>, val closed: Boolean, val factor: Double)

    companion object {
        private val cache = mutableMapOf<Triple<Style, Int, CrossFlowerShape>, StyledRosace>()

        fun of(style: Style, rotations: Int, crossShape: CrossFlowerShape = CrossFlowerShape.C2): StyledRosace = synchronized(cache) {
            cache.getOrPut(Triple(style, rotations, crossShape)) { StyledRosace(style, rotations, crossShape) }
        }

        /** Plombs fins entre les pièces, en multiple de la largeur de la recette. */
        const val FINE = 0.6
    }

    val pieces = mutableListOf<Polygon>()
    val roles = mutableListOf<String>()
    val leads = mutableListOf<Lead>()
    val hasStone: Boolean get() = style in stoneStyles

    init {
        require(rotations in 4..48) { "rotations doit être entre 4 et 48 (reçu : $rotations)" }
        when (style) {
            Style.ORIENTAL_ALMONDS, Style.ORIENTAL_STAR -> buildOriental()
            Style.CROSS_FLOWER_CALYX -> buildCrossFlower(shape = crossShape)
        }
        if (style !in stoneStyles) scaleToUnit(1.0 / 0.965)
    }

    /** Ajoute une pièce (recoupée si elle a des trous), avec son rôle. */
    private fun add(p: Polygon, role: String) {
        for (q in sWithoutHoles(p, (0 until rotations).map { it * 2 * PI / rotations })) {
            pieces.add(q)
            roles.add(role)
        }
    }

    private fun addLead(g: Geometry, factor: Double) {
        for (ls in sLineStrings(g)) leads.add(Lead(ls.coordinates.toList(), ls.isClosed, factor))
        for (p in sPolygons(g)) {
            leads.add(Lead(p.exteriorRing.coordinates.toList(), true, factor))
            for (i in 0 until p.numInteriorRing) leads.add(Lead(p.getInteriorRingN(i).coordinates.toList(), true, factor))
        }
    }

    private fun scaleToUnit(f: Double) {
        val t = AffineTransformation.scaleInstance(f, f)
        for (i in pieces.indices) pieces[i] = t.transform(pieces[i]) as Polygon
        for (i in leads.indices) {
            val l = leads[i]
            leads[i] = Lead(l.coords.map { Coordinate(it.x * f, it.y * f) }, l.closed, l.factor)
        }
    }

    /** La rosace placée dans le cadre (pixels). */
    fun place(width: Double, height: Double, sizeRatio: Double, orientationDegrees: Double): RosaceGuide {
        val pl = RosacePlacement(width, height, sizeRatio, orientationDegrees)
        val cells = pieces.map { pl.cell(it) }
        val unit = pieces.indices.map { RosacePiece(pieces[it], style.name, roles[it], 0.0) }
        val lines = leads.map { l ->
            val cs = if (l.closed && l.coords.size > 1) l.coords.dropLast(1) else l.coords
            RosaceLeadLine(cs.map { pl.map(it.x, it.y) }, l.closed, l.factor)
        }
        return RosaceGuide(cells, null, unit, pl.center, pl.radius, hasStone = hasStone, cellLeadFactor = FINE, leadLines = lines)
    }

    // ------------------------------------------------------------ B — orientale (B1, B2)

    private fun buildOriental() {
        val n = rotations
        val s = 2 * PI / n
        val h = s / 2
        val w1 = 0.020
        val w2 = 0.013
        val w3 = 0.008
        val rC = 0.17
        val rM = 0.60
        val rOut = 0.965
        val o = Coordinate(0.0, 0.0)
        val sk = mutableListOf<Pair<LineString, Double>>(
            sCirc(o, rOut, 720) to w1 * 1.3, sCirc(o, rC, 480) to w1, sCirc(o, rM, 720) to w1
        )
        // motif central (entre le médaillon et le cercle médian) : B1 ou B2
        val motif: CentreMotif = when (style) {
            Style.ORIENTAL_ALMONDS -> AlmondMotif(n, rC, rM, w2, w3)
            Style.ORIENTAL_STAR -> StarMotif(n, rC, rM, w2, w3, starMedallion = true)
            else -> error("buildOriental : dessin B attendu (reçu : $style)")
        }
        sk.addAll(motif.lines)
        sk.addAll(motif.medallion)
        val sSpr = 0.80
        for (i in 0 until 2 * n) {
            val a = i * h
            sk.add(sLine(listOf(sPolar(rM, a + h / 2), sPolar(sSpr, a + h / 2))) to w2)
            sk.add(sLine(ogee(sPolar(sSpr, a - h / 2), sPolar(sSpr, a + h / 2), 0.085)) to w2)
            sk.add(sCirc(sPolar(0.905, a + h / 2), 0.032, 96) to w3 * 1.3)
        }
        val stone = sUnion(sk.map { (ln, w) -> ln.buffer(w / 2, 8) })
        val disc = sPoint(o).buffer(rOut, 720)
        val ops = sPolygons(sDiff(disc, stone)).filter { it.area > 3e-5 }
        for (op in ops) {
            val rp = op.interiorPoint.coordinate
            val r = hypot(rp.x, rp.y)
            val a = atan2(rp.y, rp.x)
            var cuts = mutableListOf<LineString>()
            if (r > rM && r < sSpr + 0.02 && op.area > 0.004) {
                // lancette de la couronne : une traverse droite, une traverse en arc
                val ac = sRound(a / h) * h
                cuts.add(sLine(listOf(sPolar(0.71, ac - 0.2), sPolar(0.71, ac + 0.2))))
                cuts.add(sLine((0..24).map { k -> sPolar(0.775, ac - 0.2 + k * 0.4 / 24) }))
            }
            if (r < rC) cuts = motif.medallionCuts(op).toMutableList()
            if (r > rC && r < rM) cuts.addAll(motif.cuts(rp))
            val parts = if (cuts.isEmpty()) listOf(op) else sSplit(op, cuts)
            for (q in parts) {
                val qp = q.interiorPoint.coordinate
                val qr = hypot(qp.x, qp.y)
                val qa = atan2(qp.y, qp.x)
                val role = when {
                    qr < rC -> motif.medallionRole(q, qp)
                    qr < rM -> motif.role(qp).let { ro -> if (ro == "mid0@branch") branchTag(motif, q) else ro }
                    qr < sSpr + 0.09 -> {
                        // dégradé du pied à l'accolade, décalé une lancette sur deux
                        // (étiquettes après @ : voir RosacePalette.overrides)
                        val g = sRound(qa / h).mod(2L)
                        when {
                            qr < 0.71 -> if (g == 0L) "mid0@footA" else "mid1@footB"
                            qr < 0.775 -> if (g == 0L) "acc@middleA" else "mid0@middleB"
                            else -> if (g == 0L) "out1@ogeeA" else "acc@ogeeB"
                        }
                    }
                    else -> {
                        val dotAxis = sRound((qa - h / 2) / h) * h + h / 2
                        val dc = sPolar(0.905, dotAxis)
                        if (hypot(qp.x - dc.x, qp.y - dc.y) < 0.03) "gold" else "deepBig"
                    }
                }
                add(q, role)
            }
            addLead(op, 1.6)   // plomb de structure autour de chaque ouverture
        }
    }

    /** Pièce d'une branche de l'étoile (B2), d'après son centre de gravité :
     *  « branchA » à gauche de l'axe de la branche (sens trigonométrique),
     *  « branchB » à droite, « branchAxis » pour une pièce entière, centrée
     *  sur l'axe, « branchRoot » pour un petit triangle centré entre deux
     *  branches (RosacePalettes.ROUGE_B2, 4 nov. 2026). « branchAxisShade » :
     *  pièce d'axe d'une branche tournée à l'opposé de la lumière du rendu
     *  (haut gauche, GlassStyle.lightDirection ; orientation par défaut de la
     *  rosace, −90°), comme « almondAShade » du dessin B1 (VERT_B2, 9 nov. 2026). */
    private fun branchTag(motif: CentreMotif, q: Polygon): String {
        val c = q.centroid.coordinate
        val y = motif.local(c, motif.h).y
        return when {
            abs(y) < 1e-6 -> {
                val ax = atan2(c.y, c.x)
                val light = (cos(ax) - 0.35 * sin(ax)) / hypot(1.0, 0.35)
                if (light > -0.05) "mid0@branchAxis" else "mid0@branchAxisShade"
            }
            abs(motif.local(c, 0.0).y) < 1e-6 -> "mid0@branchRoot"   // petit triangle entre deux branches
            y > 0 -> "mid0@branchA"
            else -> "mid0@branchB"
        }
    }

    /** Arc en accolade (à contre-courbe) entre pl et pr, pointe à la hauteur hh vers l'extérieur. */
    private fun ogee(pl: Coordinate, pr: Coordinate, hh: Double, m: Int = 32): List<Coordinate> {
        val mx = (pl.x + pr.x) / 2
        val my = (pl.y + pr.y) / 2
        val rr = hypot(mx, my)
        val ox = mx / rr
        val oy = my / rr
        val apex = Coordinate(mx + ox * hh, my + oy * hh)
        val k = 0.55 * hh
        val left = sBez(pl, Coordinate(pl.x + ox * k, pl.y + oy * k), Coordinate(apex.x - ox * k, apex.y - oy * k), apex, m)
        val right = sBez(apex, Coordinate(apex.x - ox * k, apex.y - oy * k), Coordinate(pr.x + ox * k, pr.y + oy * k), pr, m)
        return left + right.drop(1)
    }

    /**
     * C2 « Croix fleurie » (briefs du 17 nov. 2026 ; prototype Python
     * /home/claude/kt/cdesign/c2b.py, planche « affinage 3 »). Unités du
     * prototype : disque de rayon 0,965, ramené à 1 à la fin (scaleToUnit).
     * - Croix évasée bleu profond, celle du dessin C (mêmes r0, hw0, hw1).
     * - Disque central (r < r0) : une seule pièce, sans plomb intérieur,
     *   ivoire « hostie » (étiquette « host » ; brief du 17 nov. au soir :
     *   l'ancien oculus, disque blanc et anneau pâle coupés en quatre,
     *   évoquait une cible) ; sa texture de verre est adoucie
     *   (rosaceTextureScale, Rosace.kt). Couronne dorée jusqu'à rG.
     * - Quatre pétales en amande (vesica) sur les diagonales, dont la pointe
     *   traverse la bordure et se termine en or. Dans chaque pétale, une
     *   FLAMME (amande dissymétrique, plus large près de la base) ; une
     *   nervure sur la diagonale ; un arc à 0,60 coupe la bande du pétale.
     * - Or (version A, « calice ») : les pétales partent de 0,19, dans la
     *   couronne, et sont dorés jusqu'à 0,30 (calice). (La version B « or
     *   discret », base de la flamme dorée jusqu'à 0,36, a été retirée le
     *   10 déc. 2026.)
     * - Fond : rayons à ±22,5° des diagonales, arc à 0,64 ; au-delà, bleu
     *   un peu plus profond (« fieldOuter »). Bordure : rayons tous les 15°.
     * Plombs : structure 2,2 (croix, couronne, bordure) ; contour des pétales
     * 1,6 ; cercle du disque central 1,2 ; joints 0,6 (FINE).
     * Rôles et étiquettes : cen0@host (disque central), cross,
     * cen1 (couronne dorée), cen1@calyx (calice), gold@petalTip
     * (pointe dans la bordure), mid1@petal (bande du pétale), mid0@flame
     * (flamme), out0 (fond intérieur), out1@fieldOuter (fond extérieur),
     * deepBig (bordure). Voir RosacePalettes.MARIAL_C2.
     */
    private fun buildCrossFlower(shape: CrossFlowerShape = CrossFlowerShape.C2) {
        val o = Coordinate(0.0, 0.0)
        val r0 = 0.12          // disque central (hostie)
        val rOut = 0.965
        val rG = 0.25          // couronne dorée
        val rB = 0.88          // bordure
        val rMid = 0.64        // arc du fond
        val hw0 = shape.hw0                        // C2 : 0,045
        val hw1 = shape.hw1                        // C2 : 0,135
        val rP0 = 0.19                             // base des pétales
        val goldR = 0.30                           // limite de l'or
        fun armHalf(x: Double) = hw0 + (hw1 - hw0) * ((x - r0) / (rOut - r0)).coerceIn(0.0, 1.0).let { Math.pow(it, shape.flareExponent) }
        fun polyOf(cs: List<Coordinate>): Polygon = SGF.createPolygon((cs + cs[0]).toTypedArray())
        // amande symétrique (deux arcs de cercle) de x0 à x1, demi-largeur w
        fun vesica(x0: Double, x1: Double, w: Double, n: Int = 60): Polygon {
            val m = (x0 + x1) / 2
            val h = (x1 - x0) / 2
            val rr = (h * h + w * w) / (2 * w)
            val cy = w - rr
            val t = Math.asin(h / rr)
            val up = (0..n).map { k -> val u = -t + 2 * t * k / n; Coordinate(m + rr * sin(u), cy + rr * cos(u)) }
            return polyOf(up + up.subList(1, n).reversed().map { Coordinate(it.x, -it.y) })
        }
        // flamme : amande dissymétrique, plus large côté base
        fun flame(x0: Double, x1: Double, w: Double, p: Double, n: Int = 80): Polygon {
            val up = (0..n).map { k -> val t = k.toDouble() / n; Coordinate(x0 + (x1 - x0) * t, w * sin(PI * Math.pow(t, p))) }
            return polyOf(up + up.subList(1, n).reversed().map { Coordinate(it.x, -it.y) })
        }
        fun arcLine(r: Double, a0: Double, a1: Double, n: Int = 120) = sLine((0..n).map { sPolar(r, a0 + (a1 - a0) * it / n) })
        fun rot(g: Geometry, a: Double) = sRotate(g, a)
        val pet = vesica(rP0, rB + 0.045, 0.165)
        val core = flame(rP0, 0.74, 0.062, 0.62)
        val diagonals = (0 until 4).map { PI / 4 + it * PI / 2 }
        val petals = diagonals.map { rot(pet, it) as Polygon }
        val allPetals = sUnion(petals)
        // croix (pour découper le fond)
        val xs = (0..60).map { r0 - 0.03 + (1.05 - r0) * it / 60 }
        val armPoly = polyOf(xs.map { Coordinate(it, armHalf(it)) } + xs.reversed().map { Coordinate(it, -armHalf(it)) })
        val crossPoly = sDiff(sUnion((0 until 4).map { rot(armPoly, it * PI / 2) }), sPoint(o).buffer(r0, 720))
        val side = xs.map { Coordinate(it, armHalf(it)) }

        val lines = mutableListOf<Pair<Geometry, String>>()
        for (a in (0 until 4).map { it * PI / 2 }) {
            lines.add(rot(sLine(side), a) to "struct")
            lines.add(rot(sLine(side.map { Coordinate(it.x, -it.y) }), a) to "struct")
        }
        lines.add(sCirc(o, r0, 720) to "second")      // disque central : une seule pièce (hostie)
        lines.add(sDiff(sCirc(o, rG, 720), allPetals) to "struct")
        lines.add(sDiff(sCirc(o, rB, 720), allPetals) to "struct")
        val goldDisc = sPoint(o).buffer(goldR, 360)
        val deg = PI / 180
        for ((q, d) in diagonals.withIndex()) {
            val pq = petals[q]
            val cq = rot(core, d)
            lines.add(sLine(pq.exteriorRing.coordinates.toList()) to "motif")
            val coreLine = sLine((cq as Polygon).exteriorRing.coordinates.toList())
            lines.add(sDiff(coreLine, goldDisc) to "fine")
            lines.add(sInter(rot(sLine(listOf(Coordinate(rP0, 0.0), Coordinate(rB + 0.095, 0.0))), d), pq.buffer(0.002)) to "fine")  // nervure
            lines.add(sInter(arcLine(goldR, d - 0.5, d + 0.5), pq) to "fine")
            lines.add(sDiff(sInter(arcLine(0.60, d - 0.4, d + 0.4), pq), cq) to "fine")
            lines.add(sInter(arcLine(rB, d - 0.2, d + 0.2), pq) to "fine")                 // pointe dorée
            for (s in listOf(1.0, -1.0)) {
                lines.add(sDiff(sLine(listOf(sPolar(rG, d + s * 22.5 * deg), sPolar(rB, d + s * 22.5 * deg))), pq) to "fine")
                for (k in 1..2) lines.add(sLine(listOf(sPolar(rB, d + s * k * 15 * deg), sPolar(1.02, d + s * k * 15 * deg))) to "fine")
            }
            lines.add(sDiff(sDiff(arcLine(rMid, d - 0.8, d + 0.8), pq), crossPoly) to "fine")
            lines.add(sDiff(sLine(listOf(sPolar(r0, d), sPolar(rG, d))), pq) to "fine")
        }
        val cut = lines.flatMap { (g, _) -> sLineStrings(g) }
        val faces = sArrangement(cut)
        for (f in faces) {
            val p = f.interiorPoint.coordinate
            val r = hypot(p.x, p.y)
            val a = atan2(p.y, p.x)
            val ka = sRound(a / (PI / 2)) * (PI / 2)
            val xa = p.x * cos(-ka) - p.y * sin(-ka)
            val ya = p.x * sin(-ka) + p.y * cos(-ka)
            val kd = sRound((a - PI / 4) / (PI / 2)) * (PI / 2) + PI / 4
            val xd = p.x * cos(-kd) - p.y * sin(-kd)
            val yd = p.x * sin(-kd) + p.y * cos(-kd)
            val local = sPoint(Coordinate(xd, yd))
            val inArm = r > r0 && abs(ya) < armHalf(xa)
            val role = when {
                r < r0 -> "cen0@host"
                inArm -> "cross"
                pet.contains(local) -> when {
                    xd < goldR -> "cen1@calyx"
                    r > rB -> "gold@petalTip"
                    core.contains(local) -> "mid0@flame"
                    else -> "mid1@petal"
                }
                r < rG -> "cen1"
                r > rB -> "deepBig"
                r < rMid -> "out0"
                else -> "out1@fieldOuter"
            }
            add(f, role)
        }
        // Les côtés des bras partent de l'intérieur du cercle r0 pour le
        // découpage ; leur plomb s'arrête au cercle.
        val centreDisc = sPoint(o).buffer(r0, 720)
        val leadLines = lines.flatMap { (g, cl) ->
            val gg = if (cl == "struct") sDiff(g, centreDisc) else g
            sLineStrings(gg).map { it to cl }
        }
        addClassLeads(leadLines, mapOf("struct" to 2.2, "motif" to 1.6, "second" to 1.2))
    }

    /** Plombs épais du dessin C2 : chaque ligne de classe struct ou second,
     *  limitée au disque (les plombs fins sont ceux entre les pièces). */
    private fun addClassLeads(lines: List<Pair<LineString, String>>, factors: Map<String, Double>) {
        val disc = sPoint(Coordinate(0.0, 0.0)).buffer(0.965, 720)
        for ((ln, cl) in lines) {
            val f = factors[cl] ?: continue
            addLead(sInter(ln, disc), f)
        }
    }
}

// ================================================================ motifs centraux de B

/**
 * Motif de la zone centrale de la rosace B (entre le cercle du médaillon,
 * rayon rC, et le cercle médian, rayon rM) : la périphérie de B ne change
 * pas d'une variante à l'autre (brief du 2 nov. 2026).
 */
private abstract class CentreMotif(val n: Int, val rC: Double, val rM: Double) {
    val s = 2 * PI / n
    val h = s / 2
    /** Barres de pierre du motif (disque entier), avec leur largeur. */
    abstract val lines: List<Pair<LineString, Double>>
    /** Rôle de couleur d'une pièce, d'après un point intérieur. */
    abstract fun role(p: Coordinate): String
    /** Plombs supplémentaires dans l'ouverture qui contient ce point (aucun par défaut). */
    open fun cuts(p: Coordinate): List<LineString> = emptyList()

    // Médaillon (dans le cercle de rayon rC). Par défaut, celui de B : un
    // hexalobe ivoire entouré d'un anneau rose très pâle en 6 pièces.
    open val medallion: List<Pair<LineString, Double>> = listOf(sFoil(Coordinate(0.0, 0.0), rC * 0.82, 6, 0.0) to 0.013)
    /** Plombs dans une ouverture du médaillon. */
    open fun medallionCuts(op: Polygon): List<LineString> =
        if (op.contains(sPoint(Coordinate(0.0, 0.0)))) emptyList()
        // anneau autour de l'hexalobe : 6 pièces (une seule pièce allongée
        // s'assombrissait sous le verre)
        else (0 until 6).map { k -> sLine(listOf(Coordinate(0.0, 0.0), sPolar(rC + 0.05, PI / 6 + k * PI / 3))) }
    /** Rôle d'une pièce du médaillon. */
    open fun medallionRole(q: Polygon, p: Coordinate): String = if (q.contains(sPoint(Coordinate(0.0, 0.0)))) "cen0" else "veryPale"

    /** Point ramené dans le repère d'un axe (x le long de l'axe, y latéral).
     *  offset = h : axes entre les secteurs (soufflets, amandes) ; 0 : axes des secteurs. */
    fun local(p: Coordinate, offset: Double): Coordinate {
        val a = atan2(p.y, p.x)
        val k = sRound((a - offset) / s)
        val t = -(k * s + offset)
        return Coordinate(p.x * cos(t) - p.y * sin(t), p.x * sin(t) + p.y * cos(t))
    }

    fun rot(pts: List<Coordinate>, a: Double) = pts.map { Coordinate(it.x * cos(a) - it.y * sin(a), it.x * sin(a) + it.y * cos(a)) }

    /** Une ligne (repère de l'axe) recopiée sur les n axes. */
    fun around(pts: List<Coordinate>, offset: Double, w: Double): List<Pair<LineString, Double>> =
        (0 until n).map { i -> sLine(rot(pts, offset + i * s)) to w }

    fun closed(pts: List<Coordinate>) = pts.dropLast(1) + pts[0]
    fun polygon(pts: List<Coordinate>) = SGF.createPolygon(closed(pts).toTypedArray())
}

/** Amande (vesica) : deux arcs de cercle de a à b sur l'axe, demi-largeur hw ; anneau fermé. */
private fun vesica(a: Double, b: Double, hw: Double, m: Int = 36): List<Coordinate> {
    val mid = (a + b) / 2
    val half = (b - a) / 2
    val rad = (hw * hw + half * half) / (2 * hw)
    val cy = -(rad - hw)                       // centre de l'arc supérieur
    val t0 = atan2(-cy, a - mid)
    val t1 = atan2(-cy, b - mid)
    val upper = (0..m).map { k -> val t = t0 + (t1 - t0) * k / m; Coordinate(mid + rad * cos(t), cy + rad * sin(t)) }
    val lower = upper.reversed().drop(1).map { Coordinate(it.x, -it.y) }
    return upper + lower   // le dernier point (a, 0) répète le premier
}

/**
 * B1 — AMANDES. Sur chaque axe entre deux secteurs, une grande amande effilée
 * à double contour (une bande, puis une amande intérieure coupée selon son
 * axe) ; entre deux grandes amandes, près du cercle médian, une petite amande.
 * Le fond reste le « grand disque » sombre de B.
 */
private class AlmondMotif(n: Int, rC: Double, rM: Double, w2: Double, w3: Double) : CentreMotif(n, rC, rM) {
    private val outer = vesica(rC + 0.035, rM - 0.015, 0.062)
    private val inner = vesica(rC + 0.085, rM - 0.065, 0.036)
    private val small = vesica(rM - 0.17, rM - 0.015, 0.026)
    private val outerPoly = polygon(outer)
    private val innerPoly = polygon(inner)
    private val smallPoly = polygon(small)
    override val lines = around(outer, h, w2) + around(inner, h, w3 * 1.3) + around(small, 0.0, w3 * 1.3)
    override fun role(p: Coordinate): String {
        val q = sPoint(local(p, h))
        return when {
            innerPoly.contains(q) -> "mid1@" + almondHalfTag(p)
            outerPoly.contains(q) -> "mid0"
            smallPoly.contains(sPoint(local(p, 0.0))) -> "mid1@small"
            else -> "acc"
        }
    }
    /** Moitié d'une grande amande (coupée selon son axe) : « almondA » du côté
     *  gauche de l'axe (sens trigonométrique, le même pour toutes : un léger
     *  mouvement tournant), « almondB » de l'autre. « almondAShade » : moitié A
     *  d'une amande tournée à l'opposé de la lumière du rendu (haut gauche,
     *  GlassStyle.lightDirection ; orientation par défaut de la rosace, −90°).
     *  Étiquettes utilisées par RosacePalettes.ROUGE_B1 (4 nov. 2026). */
    private fun almondHalfTag(p: Coordinate): String {
        // qualificatif « #axis » : demi-amande dont le secteur de 30° (compté
        // depuis l'axe 0) tombe sur l'un des quatre axes ; il départage, de part
        // et d'autre de chaque axe, une amande entièrement claire et une amande
        // entièrement soutenue (NOEL_B1, 11 nov. 2026). Les palettes qui ne
        // définissent pas « …#axis » prennent la couleur de l'étiquette seule.
        val axis = if (Math.floorMod(sRound(atan2(p.y, p.x) / (PI / 6)), 3L) == 0L) "#axis" else ""
        if (local(p, h).y <= 0) return "almondB$axis"
        val ax = sRound((atan2(p.y, p.x) - h) / s) * s + h
        val light = (cos(ax) - 0.35 * sin(ax)) / hypot(1.0, 0.35)
        return (if (light < -0.5) "almondAShade" else "almondA") + axis
    }
    /** Médaillon : une croix de quatre amandes (mandorles) ivoire, sur les
     *  axes, dans un fond rose très pâle. */
    private val crossAlmond = vesica(0.028, rC - 0.022, 0.042)
    override val medallion = (0 until 4).map { k -> sLine(rot(crossAlmond, k * PI / 2)) to w3 * 1.3 }
    override fun medallionCuts(op: Polygon): List<LineString> = emptyList()
    override fun medallionRole(q: Polygon, p: Coordinate): String {
        val a = atan2(p.y, p.x)
        val k = sRound(a / (PI / 2)) * (PI / 2)
        val l = Coordinate(p.x * cos(-k) - p.y * sin(-k), p.x * sin(-k) + p.y * cos(-k))
        return if (polygon(crossAlmond).contains(sPoint(l))) "cen0" else "veryPale"
    }

    /** Amande intérieure coupée selon son axe (subdivision discrète) ; le
     *  fond, qui entoure toutes les amandes, est recoupé le long de leurs axes. */
    override fun cuts(p: Coordinate): List<LineString> {
        val l = local(p, h)
        if (role(p) == "acc") return (0 until 2 * n).map { k -> sLine(listOf(Coordinate(0.0, 0.0), sPolar(1.2, k * h))) }
        if (!innerPoly.contains(sPoint(l))) return emptyList()
        val a = atan2(p.y, p.x)
        val ax = sRound((a - h) / s) * s + h
        return listOf(sLine(listOf(sPolar(rC, ax), sPolar(rM, ax))))
    }
}

/**
 * B2 — ÉTOILE ENTRELACÉE. Les cordes d'un polygone étoilé {n/skip}, tracées
 * comme des rubans (deux barres parallèles), se croisent et dessinent une
 * étoile à n branches ; les rubans semblent se prolonger d'une branche à
 * l'autre. Elles s'arrêtent sur un cercle (rayon rS) qui laisse autour du
 * médaillon une couronne lumineuse, sans croisements serrés.
 */
private class StarMotif(n: Int, rC: Double, rM: Double, w2: Double, w3: Double, val starMedallion: Boolean = true, val skip: Int = 5, val band: Double = 0.013) : CentreMotif(n, rC, rM) {
    private val rS = rC + 0.075
    private val tips = (0 until n).map { j -> sPolar(rM, h + j * s) }
    private val chords = (0 until n).map { j -> tips[j] to tips[(j + skip) % n] }
    private fun offsetLine(a: Coordinate, b: Coordinate, d: Double): LineString {
        val dx = b.x - a.x
        val dy = b.y - a.y
        val l = hypot(dx, dy)
        val nx = -dy / l * d
        val ny = dx / l * d
        val ext = 0.2   // prolongée, puis coupée au cercle médian (anneau ring)
        val ux = dx / l * ext
        val uy = dy / l * ext
        return sLine(listOf(Coordinate(a.x + nx - ux, a.y + ny - uy), Coordinate(b.x + nx + ux, b.y + ny + uy)))
    }
    // Rubans coupés AU cercle médian, dont la pierre les recouvre : coupés
    // au-delà (rM + 0,01, avant le 3 nov. 2026), ils débordaient de la pierre
    // et entaillaient le pied des lancettes de la couronne.
    private val ring = sPoint(Coordinate(0.0, 0.0)).buffer(rM, 720).let { sDiff(it, sPoint(Coordinate(0.0, 0.0)).buffer(rS, 480)) }
    override val lines = chords.flatMap { (a, b) ->
        listOf(-band, band).flatMap { d -> sLineStrings(sInter(offsetLine(a, b, d), ring)).map { it to w3 * 1.3 } }
    } + listOf(sCirc(Coordinate(0.0, 0.0), rS, 480) to w2)
    /** Distance signée d'un point à la droite ab (positive du côté de q). */
    private fun side(p: Coordinate, a: Coordinate, b: Coordinate, q: Coordinate): Double {
        val dx = b.x - a.x
        val dy = b.y - a.y
        val l = hypot(dx, dy)
        val c = (dx * (p.y - a.y) - dy * (p.x - a.x)) / l
        val o = (dx * (q.y - a.y) - dy * (q.x - a.x)) / l
        return if (o >= 0) c else -c
    }
    /** Médaillon : une étoile rayonnante à n branches effilées (l'étoile de
     *  Bethléem), pointes dorées et cœur ivoire, sur un fond rose très pâle. */
    private val starOuter = rC - 0.014
    private val starInner = 0.068
    private val starRing = (0 until 2 * n).map { k -> if (k % 2 == 0) sPolar(starOuter, h + k * h) else sPolar(starInner, h + k * h) }
    private val innerRing = (0 until n).map { k -> sPolar(starInner, h + (2 * k + 1) * h) }
    // Variante « médaillon architectural » : un quadrilobe ivoire (lobes sur
    // les axes, lecture discrète d'une croix), anneau rose très pâle en 4 pièces.
    override val medallion = if (starMedallion) listOf(sLine(starRing + starRing[0]) to w3 * 1.3)
    else listOf(sFoil(Coordinate(0.0, 0.0), rC * 0.82, 4, 0.0) to w2)
    override fun medallionCuts(op: Polygon): List<LineString> {
        val centre = op.contains(sPoint(Coordinate(0.0, 0.0)))
        return when {
            starMedallion -> if (centre) listOf(sLine(innerRing + innerRing[0])) else emptyList()
            centre -> emptyList()
            else -> (0 until 4).map { k -> sLine(listOf(Coordinate(0.0, 0.0), sPolar(rC + 0.05, PI / 4 + k * PI / 2))) }
        }
    }
    override fun medallionRole(q: Polygon, p: Coordinate): String {
        if (!starMedallion) return if (q.contains(sPoint(Coordinate(0.0, 0.0)))) "cen0" else "veryPale"
        val inStar = SGF.createPolygon((starRing + starRing[0]).toTypedArray()).contains(sPoint(p))
        val inCore = SGF.createPolygon((innerRing + innerRing[0]).toTypedArray()).contains(sPoint(p))
        return when {
            inCore -> "cen0"
            inStar -> "gold@medallionStar"   // étoile du médaillon (NOEL_B2) ; sinon or des perles
            else -> "veryPale"
        }
    }

    override fun role(p: Coordinate): String {
        if (hypot(p.x, p.y) < rS) return "cen1"                                  // couronne autour du médaillon
        if (chords.any { (a, b) -> abs(side(p, a, b, Coordinate(0.0, 0.0))) < band }) return "mid1"   // rubans
        // branche : entre les deux cordes issues de la pointe la plus proche
        val a = atan2(p.y, p.x)
        val j = sRound((a - h) / s).mod(n.toLong()).toInt()
        val tip = tips[j]
        val onAxis = sPolar(0.5 * rM, h + j * s)
        val inBranch = side(p, tip, tips[(j + skip) % n], onAxis) > 0 && side(p, tip, tips[(j - skip).mod(n)], onAxis) > 0
        // « mid0@branch » : précisé par branchTag (moitié A, B, ou pièce d'axe)
        return if (inBranch) "mid0@branch" else "acc"
    }
}