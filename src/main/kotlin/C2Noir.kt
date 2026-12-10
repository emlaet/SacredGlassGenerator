import org.locationtech.jts.geom.Coordinate
import org.locationtech.jts.geom.Geometry
import org.locationtech.jts.geom.GeometryFactory
import org.locationtech.jts.geom.LineString
import org.locationtech.jts.geom.MultiLineString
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
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/*
 * C2 NOIRE — rosace C2 « Croix fleurie » (version A, calice) en verre noir.
 *
 * La C2 noire n'utilise pas de RosacePalette : ses couleurs sont calculées
 * pièce par pièce à partir de MATIÈRES (ObsidianFrostMaterials, « obsidienne
 * et givre ») : fond velours d'obsidienne bleu-noir, pétales de givre, corps
 * des pétales en graphite translucide, croix argent, lumière issue de
 * l'hostie. Aucun tirage aléatoire : la variation d'une pièce à l'autre ne
 * dépend que de sa position.
 *
 * La version de la collection est C2Noire.recette(base) (en fin de fichier) :
 * croix argent foncé et lumière directionnelle 10, validée le 9 déc. 2026.
 *
 * Historique : exploration du 18 au 24 nov. 2026 (phases 13 à 25 : six
 * variantes Obsidienne et givre, Onyx et nacre, Black Reliquary, puis
 * transmission du verre sombre, modèle optique, diffusion, soudures, etc.),
 * croix changée le 9 déc. Le code de ces essais a été retiré le 9 déc. 2026 ;
 * il reste dans l'historique Git (commit 109af88 et antérieurs). Décisions :
 * document du projet « Rosace C2 Croix fleurie 2026-11-17 ».
 *
 * Réglages de rendu propres à la C2 noire, portés par VitrailConfig :
 * darkGlassTransmission, glassOptics (GlassOptics.kt / Glass.kt),
 * glassDiffusion (GlassDiffusion.kt), pieceTweaks, leadJoints, trimLeadEnds,
 * rosaceLight. Option du moteur non utilisée par la version retenue :
 * finitions métalliques (ObsidianFrostMaterials.metals). Les autres options
 * d'essai (reflet continu des pétales, plombs du fond d'une autre couleur,
 * plombs fins par catégorie) ont été retirées le 10 déc. 2026.
 */

// ================================================================ réglages

/** Couleur d'une matière sur les deux faces d'un pétale (de part et d'autre
 *  de la nervure). Faces en miroir : la face claire regarde toujours le bras
 *  vertical de la croix. */
data class FacePair(val light: String, val dark: String)

/** Lumière concentrée autour de l'hostie : +amount (clarté OKLab) au centre,
 *  décroissance gaussienne de largeur width (en part du rayon). */
data class C2Glow(val amount: Double, val width: Double)

/** Finition métallique d'une pièce, appliquée sur sa couleur éclairée :
 *  patine (part de la couleur de patine), variation d'une pièce à l'autre,
 *  reflet froid sur une partie des pièces, lumière intérieure facultative. */
data class C2Metal(
    val patina: String,
    val patinaAmount: Double,
    val variation: Double,
    val coolReflect: String? = null,
    val coolAmount: Double = 0.0,
    val innerLight: Double = 0.0,
    val innerWidth: Double = 1.0
)

/** Les matières d'une variante. Une seule famille depuis le 9 déc. 2026
 *  (obsidienne et givre) ; Onyx et nacre et Black Reliquary ont été retirées. */
sealed interface C2NoirMaterials

/** Obsidienne et givre : fond velours d'obsidienne, pétales de givre,
 *  nervure (et éventuellement base des pétales et triangles du calice) en
 *  obsidienne. Lumière issue de l'hostie (C2Glow) sur le fond, la croix et
 *  les pétales. */
data class ObsidianFrostMaterials(
    val fieldTones: List<String>,
    val fieldGlow: C2Glow,
    val fieldGrain: Double,
    val crossColors: List<String>,         // cœur, bras, extrémité (dans la bordure)
    val crossGlow: C2Glow,
    val crossGrain: Double,
    val crossBlue: Double,
    val calyx: String,
    val tip: String,
    val petalGlow: C2Glow,
    val petalGrain: Double,
    val petalBase: FacePair,               // partie du pétale proche du calice (jusqu'à l'arc 0,60)
    val petalTip: FacePair,                // partie extérieure du pétale
    val vein: FacePair,                    // nervure (« flamme »)
    /** true : la base des pétales prend la matière de la nervure (V1-bc). */
    val baseAsVein: Boolean,
    /** true : les 8 triangles du calice prennent la matière de la nervure. */
    val calyxAsVein: Boolean,
    /** Part de la lumière de l'hostie retirée sur les pièces de nervure
     *  (0 : aucune ; 0,7 : obsidienne plus noire). */
    val veinLightCut: Double,
    /** Finitions métalliques, par rôle de pièce ("cross", "cen1" = anneau du calice). */
    val metals: Map<String, C2Metal> = emptyMap(),
    /** Texture du verre par rôle de pièce (1,0 sinon ; hostie : HOST_TEXTURE_SCALE). */
    val textures: Map<String, Double> = emptyMap(),
    /** Verre de la bordure. */
    val border: String = "#15171A",
    /** Phase 16 : lumière commune à toute la rosace, comme dans la rosace bleue
     *  (même formule que RosacePalette.lightAmount : plus clair en haut à
     *  gauche, plus sombre en bas à droite), en clarté OKLab ajoutée au
     *  maximum (0,04 = ±0,04). Toutes les pièces sauf l'hostie et la bordure
     *  (qui descendrait sinon au niveau du plomb). 0 = aucune. */
    val directionalLight: Double = 0.0,
    /** Phase 16 (V1-BC) : le corps gris du pétale (matière de la nervure :
     *  base, nervure, triangles du calice) s'éclaircit de pièce en pièce en
     *  allant du calice vers les pointes givrées, de 0 à cette clarté OKLab. */
    val veinGradient: Double = 0.0,
    /** Phase 21 (exploration chromatique) : profondeur du fond selon le rayon,
     *  en clarté OKLab : +fieldRadial au bord intérieur du fond (près de la
     *  fleur), −fieldRadial au bord extérieur (près de la bordure), linéaire
     *  entre les deux. 0 = aucune. */
    val fieldRadial: Double = 0.0,
    /** Phase 23 : givre des pétales sans lumière de l'hostie ni grain, pour
     *  que deux pièces de même couleur aient exactement la même teinte. */
    val frostUniform: Boolean = false
) : C2NoirMaterials

/** Une variante complète. */
data class C2NoirVariant(
    /** Identifiant (sans effet sur le rendu). */
    val id: String,
    val label: String,
    val materials: C2NoirMaterials,
    /** Silhouette de la croix (géométrie) ; C2 = croix de référence. */
    val crossShape: CrossFlowerShape = CrossFlowerShape.C2,
    /** Couleur de tous les plombs (et du contour extérieur). */
    val leadColor: String = "#2E2A2A",
    /** Verre noir traversé par la lumière : transmission maximale du verre
     *  sombre (VitrailConfig.darkGlassTransmission) ; null = verre actuel. */
    val transmission: Double? = null
)

// ================================================================ couleurs (identiques aux aperçus Python)

/** Couleurs 0xRRGGBB et opérations en OKLab, arrondies à 8 bits à chaque étape
 *  (arrondi « demi vers le pair », comme Python). */
internal object C2Color {
    fun parse(h: String): Int = h.removePrefix("#").toInt(16)
    /** Couleur sRGB, comme toutes les palettes du projet (ColorRGBa.fromHex).
     *  ⚠ Ne pas utiliser le constructeur ColorRGBa(r, g, b) : sa linéarité
     *  par défaut est LINEAR, et OpenRNDR éclaircit alors fortement les
     *  couleurs sombres à l'affichage (#151A20 rendu vers #515A63) — c'était
     *  la cause des noirs « gris » des premiers rendus de la phase 14. */
    fun toColor(c: Int): ColorRGBa = ColorRGBa.fromHex("#%06X".format(c))
    private fun lin(c: Double) = if (c <= 0.04045) c / 12.92 else Math.pow((c + 0.055) / 1.055, 2.4)
    private fun gam(c: Double) = if (c <= 0.0031308) 12.92 * c else 1.055 * Math.pow(c, 1 / 2.4) - 0.055
    fun toOk(c: Int): DoubleArray {
        val r = lin((c shr 16 and 255) / 255.0); val g = lin((c shr 8 and 255) / 255.0); val b = lin((c and 255) / 255.0)
        val l = Math.pow(0.4122214708 * r + 0.5363325363 * g + 0.0514459929 * b, 1.0 / 3)
        val m = Math.pow(0.2119034982 * r + 0.6806995451 * g + 0.1073969566 * b, 1.0 / 3)
        val s = Math.pow(0.0883024619 * r + 0.2817188376 * g + 0.6299787005 * b, 1.0 / 3)
        return doubleArrayOf(0.2104542553 * l + 0.7936177850 * m - 0.0040720468 * s,
            1.9779984951 * l - 2.4285922050 * m + 0.4505937099 * s,
            0.0259040371 * l + 0.7827717662 * m - 0.8086757660 * s)
    }
    fun fromOk(L: Double, a: Double, b: Double): Int {
        val l0 = L + 0.3963377774 * a + 0.2158037573 * b; val m0 = L - 0.1055613458 * a - 0.0638541728 * b; val s0 = L - 0.0894841775 * a - 1.2914855480 * b
        val l = l0 * l0 * l0; val m = m0 * m0 * m0; val s = s0 * s0 * s0
        val r = 4.0767416621 * l - 3.3077115913 * m + 0.2309699292 * s
        val g = -1.2684380046 * l + 2.6097574011 * m - 0.3413193965 * s
        val bb = -0.0041960863 * l - 0.7034186147 * m + 1.7076147010 * s
        fun to8(v: Double) = Math.rint(gam(max(0.0, v)).coerceIn(0.0, 1.0) * 255).toInt()
        return (to8(r) shl 16) or (to8(g) shl 8) or to8(bb)
    }
    /** Clarté + dL (bornée à 0..1), et b − db. */
    fun addL(c: Int, dL: Double, db: Double = 0.0): Int { val o = toOk(c); return fromOk((o[0] + dL).coerceIn(0.0, 1.0), o[1], o[2] - db) }
    fun mix(x: Int, y: Int, t: Double): Int { val a = toOk(x); val b = toOk(y); return fromOk(a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t, a[2] + (b[2] - a[2]) * t) }
}

/** Ce qu'il faut savoir d'une pièce pour la colorer (unités de la rosace). */
internal class C2Piece(val role: String, polygon: Polygon) {
    val cx: Double; val cy: Double; val px: Double; val py: Double
    init {
        val c = polygon.centroid; cx = c.x; cy = c.y
        val p = polygon.interiorPoint; px = p.x; py = p.y
    }
    val r = hypot(cx, cy)
    val seg = if (r < 0.3) 0 else if (r < 0.8) 1 else 2
    private val a = atan2(py, px)
    private val u = pyMod(a - PI / 4 + PI / 4, PI / 2) - PI / 4
    private val kd = Math.rint((a - PI / 4) / (PI / 2)) * (PI / 2) + PI / 4
    /** Partie du pétale proche du calice (jusqu'à l'arc 0,60). */
    val inner = px * cos(-kd) - py * sin(-kd) < 0.60 / 0.965
    private val plusSide = u > 0
    /** Quart : 0 NE, 1 SE, 2 SO, 3 NO (à l'écran). */
    val quad = pyMod(Math.rint((a - PI / 4) / (PI / 2)), 4.0).toInt()
    /** Face claire (faces en miroir : la face claire regarde le bras vertical). */
    val lightFace = plusSide != (quad == 0 || quad == 2)
    val isField = role == "out0" || role == "out1@fieldOuter"

    // variations lentes selon la position (mêmes formules que les aperçus)
    fun noise(x: Double, y: Double): Double { val v = sin(x * 12.9898 + y * 78.233) * 43758.5453; return v - floor(v) }
    fun grain(amount: Double) = amount * (noise(cx * 3.1, cy * 2.7) - 0.5) * 2
    fun smooth(): Double { val a = atan2(cy, cx); return 0.5 * sin(1.7 * a + 0.9) + 0.3 * sin(3.1 * a - 1.4 + 2.0 * r) + 0.2 * cos(5.0 * r + a) }
    fun pnoise(seed: Double = 0.0): Double { val a = atan2(cy, cx); val n = 0.6 * sin(2.3 * a + 0.7 + seed + 4.0 * r) + 0.4 * sin(5.1 * a - 1.2 + 2 * seed - 6.0 * r); return n.coerceIn(-1.0, 1.0) }
    private val rn = ((r - 0.13) / 0.80).coerceIn(0.0, 1.0)
    fun gauss(w: Double) = exp(-(rn / w) * (rn / w))
    fun glow(g: C2Glow) = g.amount * gauss(g.width)
    fun tone(tones: List<String>): Int { val j = smooth() * 0.5 + 0.5; return C2Color.parse(tones[min(tones.size - 1, (j * tones.size).toInt())]) }
    fun face(p: FacePair) = C2Color.parse(if (lightFace) p.light else p.dark)
    companion object {
        fun pyMod(x: Double, m: Double): Double { val r = x % m; return if (r < 0) r + m else r }
    }
}

private fun metal(col: Int, p: C2Piece, mt: C2Metal): Int {
    var c = C2Color.mix(col, C2Color.parse(mt.patina), mt.patinaAmount)
    val n = p.pnoise()
    c = C2Color.addL(c, mt.variation * n)
    if (mt.coolReflect != null && n > 0) c = C2Color.mix(c, C2Color.parse(mt.coolReflect), mt.coolAmount * n)
    if (mt.innerLight != 0.0) c = C2Color.addL(c, mt.innerLight * p.gauss(mt.innerWidth))
    return c
}

/** Rôle effectif d'une pièce (la base des pétales ou les triangles du calice
 *  peuvent prendre la matière de la nervure). */
private fun effectiveRole(m: C2NoirMaterials, p: C2Piece): String = when {
    m is ObsidianFrostMaterials && m.baseAsVein && p.role == "mid1@petal" && p.inner -> "mid0@flame"
    m is ObsidianFrostMaterials && m.calyxAsVein && p.role == "cen1@calyx" -> "mid0@flame"
    else -> p.role
}

private fun obsidianFrostColor(m: ObsidianFrostMaterials, p: C2Piece, role: String): Int {
    val P = C2Color
    var c = when {
        role == "cen0@host" -> P.parse("#F2F3F4")
        role == "deepBig" -> P.parse(m.border)
        role == "cross" -> P.addL(P.parse(m.crossColors[p.seg]), p.glow(m.crossGlow) + p.grain(m.crossGrain), m.crossBlue)
        p.isField -> P.addL(p.tone(m.fieldTones), p.glow(m.fieldGlow) + p.grain(m.fieldGrain) +
                m.fieldRadial * (1.0 - 2.0 * ((p.r - 0.30) / (0.90 - 0.30)).coerceIn(0.0, 1.0)))
        role == "cen1" || role == "cen1@calyx" -> P.parse(m.calyx)
        role == "gold@petalTip" -> P.parse(m.tip)
        role == "mid1@petal" && m.frostUniform -> p.face(if (p.inner) m.petalBase else m.petalTip)
        role == "mid1@petal" -> P.addL(p.face(if (p.inner) m.petalBase else m.petalTip), p.glow(m.petalGlow) + p.grain(m.petalGrain))
        role == "mid0@flame" -> P.addL(p.face(m.vein), p.glow(m.petalGlow) + p.grain(m.petalGrain))
        else -> P.parse("#FF00FF")
    }
    if (m.veinLightCut != 0.0 && role == "mid0@flame") c = P.addL(c, -m.veinLightCut * p.glow(m.petalGlow))
    m.metals[role]?.let { c = metal(c, p, it) }
    if (m.veinGradient != 0.0 && role == "mid0@flame") {
        val t = ((p.r - 0.18) / (0.50 - 0.18)).coerceIn(0.0, 1.0)
        c = P.addL(c, m.veinGradient * t * t * (3 - 2 * t))
    }
    if (m.directionalLight != 0.0 && role != "cen0@host" && role != "deepBig") {
        val k = hypot(1.0, 0.35)
        c = P.addL(c, m.directionalLight * (p.cx / k - 0.35 * p.cy / k))
    }
    return c
}

/** Couleur et texture de chaque pièce d'une variante. */
class C2NoirPieceData(val colors: List<ColorRGBa>, val rgb: List<Int>, val textureScales: List<Double>)

private val c2PieceCache = IdentityHashMap<List<RosacePiece>, MutableMap<C2NoirVariant, C2NoirPieceData>>()

fun c2NoirPieceData(unitPieces: List<RosacePiece>, v: C2NoirVariant): C2NoirPieceData = synchronized(c2PieceCache) {
    c2PieceCache.getOrPut(unitPieces) { mutableMapOf() }.getOrPut(v) {
        val m = v.materials
        val rgb = mutableListOf<Int>(); val tex = mutableListOf<Double>()
        for (u in unitPieces) {
            val p = C2Piece(u.role, u.polygon)
            val role = effectiveRole(m, p)
            rgb += when (m) {
                is ObsidianFrostMaterials -> obsidianFrostColor(m, p, role)
            }
            tex += if (role == "cen0@host") HOST_TEXTURE_SCALE else when (m) {
                is ObsidianFrostMaterials -> m.textures[role] ?: 1.0
            }
        }
        C2NoirPieceData(rgb.map { C2Color.toColor(it) }, rgb, tex)
    }
}

/** Remplace les couleurs des pièces par celles de la variante (aucun tirage). */
fun applyC2NoirColors(guide: RosaceGuide, cellColors: MutableList<ColorRGBa>, v: C2NoirVariant) {
    val d = c2NoirPieceData(guide.unitPieces, v)
    for (i in cellColors.indices) cellColors[i] = d.colors[i]
}

// ================================================================ la C2 noire de la collection

/** LA C2 NOIRE DE LA COLLECTION (exports/collection/Noir_C2.png), validée le
 *  9 déc. 2026 : « obsidienne et givre » V1-BC (corps des pétales graphite
 *  bleu-noir), croix argent foncé, lumière directionnelle 10.
 *  Écrite en clair le 9 déc. 2026 : rendu identique, pièce par pièce, à
 *  l'ancienne C2NoirGlassStudy.c2NoireReference (essai
 *  « Noir_C2-argent-fonce-lumiere10 »). */
object C2Noire {

    /** Matières : couleurs propres de chaque matière, avant les lumières. */
    val MATIERES = ObsidianFrostMaterials(
        // Fond : cinq tons bleu-noir répartis lentement autour de la fleur,
        // un peu plus clairs près de la fleur, plus sombres près de la
        // bordure (fieldRadial).
        fieldTones = listOf("#15191E", "#1B1F25", "#22272E", "#2A3038", "#323942"),
        fieldGlow = C2Glow(amount = 0.04, width = 0.5),
        fieldGrain = 0.012,
        // Croix argent foncé : cœur, bras, extrémité dans la bordure.
        crossColors = listOf("#A0A5AB", "#80878F", "#595F67"),
        crossGlow = C2Glow(amount = 0.06, width = 0.6),
        crossGrain = 0.03,
        crossBlue = 0.0,
        calyx = "#B6BCC3",
        tip = "#F4F6F8",
        petalGlow = C2Glow(amount = 0.1, width = 0.45),
        petalGrain = 0.01,
        // Givre des pétales (face claire, face sombre) : base, puis pointe.
        petalBase = FacePair("#F2F5F8", "#CED4DB"),
        petalTip = FacePair("#E1E6EC", "#BEC6CF"),
        // Corps des pétales (nervure, base, triangles du calice) : graphite bleu-noir.
        vein = FacePair("#2F343A", "#282C32"),
        baseAsVein = true,
        calyxAsVein = true,
        veinLightCut = 0.0,
        textures = mapOf("mid0@flame" to 0.45, "mid1@petal" to 1.8, "gold@petalTip" to 1.8),
        border = "#1B1E22",
        veinGradient = 0.27,
        fieldRadial = 0.022
    )

    /** Plombs (et contour extérieur). */
    const val PLOMB = "#050608"

    val VARIANTE = C2NoirVariant(
        id = "C2N-argent-fonce",
        label = "C2 noire — obsidienne et givre, croix argent foncé",
        materials = MATIERES,
        leadColor = PLOMB,
        // Verre noir traversé par la lumière (VitrailConfig.darkGlassTransmission).
        transmission = 2.7
    )

    /** Recette complète, à partir de la recette de base de TemplateProgram. */
    fun recette(base: VitrailConfig): VitrailConfig = base.copy(
        compositionSystem = CrossFlowerRosaceCompositionSystem(crossShape = VARIANTE.crossShape),
        segmentationSystem = RosaceSegmentationSystem(),
        curvatureAmount = 0.0,
        leadStyle = base.leadStyle.copy(width = 1.2, color = ColorRGBa.fromHex(PLOMB)),
        glassStyle = base.glassStyle.copy(opalescenceStrength = 0.05),
        c2Noir = VARIANTE,
        darkGlassTransmission = VARIANTE.transmission,
        printFormat = PrintFormat(300.0, 300.0, 300.0),
        // Modèle optique : lumière qui traverse, épaisseur du verre (le
        // verre clair ne fait que s'assombrir), lueur au centre.
        glassOptics = GlassOptics(fieldStrength = 0.22, thickness = true, centerGlow = 0.8,
            thicknessScale = 2.5, clearGlassDarkenOnly = true),
        // Diffusion de la lumière dans le verre, arrêtée par les plombs.
        glassDiffusion = GlassDiffusion(radius = 0.02, amount = 0.5),
        pieceTweaks = mapOf(
            // Corps des pétales et triangles du calice : verre épais, clarté plafonnée.
            "mid0@flame" to PieceTweak(thicknessScale = 2.2, thicknessInward = true, maxLightness = 0.7),
            "mid1@petal" to PieceTweak(thicknessScale = 2.2, thicknessInward = true, maxLightness = 0.7),
            "cen1@calyx" to PieceTweak(thicknessScale = 2.2, thicknessInward = true, maxLightness = 0.7),
            // Hostie opaline neutre.
            "cen0@host" to PieceTweak(color = "#EDEFF0", textureScale = 0.55, thicknessScale = 1.8)),
        // Soudures aux croisements des plombs, sauf sur le contour et sur les
        // extrémités des plombs épais qui s'arrêtent sur un plomb fin.
        leadJoints = LeadJoints(sizeFactor = 1.15, onRim = false, skipThinEnds = true),
        trimLeadEnds = true,
        rosaceLight = 10.0
    )
}