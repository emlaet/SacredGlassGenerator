/*
 * FairePartRendu.kt — rendu du faire-part de communion à la colombe (carte carrée 141 × 141 mm, angles de 8 mm).
 *
 * Même procédé que les rendus validés en Python (palettes33 / palettes30, matiere.py, fond.py, echelle.py) :
 *   1. Verre, sur une toile ×4 (624 u → 2496 px) : couleur de la pièce × lumière « douce » commune × texture infime
 *      × légère variation propre à chaque pièce. Purement multiplicatif (règle 5 du projet) : rien n'éclaircit.
 *      Le disque (médaillon) a une texture adoucie (0,003 au lieu de 0,010), comme l'hostie de C2.
 *   2. Fond perdu Gelato de 4 mm : bords du verre prolongés, plombs qui touchent le bord prolongés dans le fond perdu.
 *   3. Plombs hiérarchisés : joints (1,0 u), puis principaux (1,3 u), puis contour du médaillon (1,2 u).
 *   4. Colombe « Harmonie » (matière V4 corrigée), rameau V8-A et bec, rendus à l'échelle d'origine puis réduits à 0,64
 *      et posés en (110,4 ; 82,2) u.
 *   5. Sorties : fichier d'impression 149 × 149 mm (fond perdu compris, 1760 px à 300 ppp) et aperçu 141 × 141 mm
 *      (format fini, 1665 px à 300 ppp). Angles droits : l'arrondi de 8 mm est fait par Gelato à la découpe.
 *
 * Verre : trois matières au choix (voir Verre) ; DOUX est celle des rendus validés en Python.
 *
 * Écart connu avec les rendus Python : le bruit de la texture du verre et de la colombe vient d'un autre générateur
 * aléatoire (amplitude ≤ 1 %), et le tracé des polygones diffère d'un pixel par endroits sur la toile ×4. Les couleurs,
 * la géométrie, les plombs et les variations par pièce sont identiques.
 */

import java.awt.geom.Ellipse2D
import java.util.Random
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.math.sqrt
import kotlin.math.tanh
import FairePartOutils.Toile

object FairePartRendu {
    const val S = 4.0                                   // suréchantillonnage de la toile de travail
    const val CARTE = 624.0                             // côté de la carte en unités (u)
    const val U_PAR_MM = CARTE / 141.0
    const val FOND_PERDU = 4 * U_PAR_MM                 // 4 mm (Gelato)
    val EPAISSEUR = mapOf("secondaire" to 1.0, "principal" to 1.3, "contour" to 1.2)
    val MEDAILLON = mapOf("F1_v3" to 12, "H11A3_A1" to 15)
    const val ECHELLE_COLOMBE = 0.64; const val TX = 110.4; const val TY = 82.2
    const val PX_APERCU = 1665                          // 141 mm à 300 ppp
    const val PX_IMPRESSION = 1760                      // 149 mm à 300 ppp

    /** Pièces d'accent (couronne et bande d'H11A3 ; archivolte, clé et base de F1). */
    val ACCENTS = mapOf("F1_v3" to setOf(9, 10, 11, 2, 6), "H11A3_A1" to setOf(8, 0, 3, 4, 5, 9, 10, 11, 12, 13, 14))
    /** Double filet (essai) : plombs entre ces pièces d'architecture et l'extérieur. */
    private val DOUBLE = mapOf("F1_v3" to (setOf(9, 10, 11) to setOf(8, 3, 5, 1, 7)), "H11A3_A1" to (setOf(8, 0, 3) to setOf(1, 2, 6, 7)))

    /**
     * Traitement graphique d'une carte (briefs du 17 déc. 2026 : matière du verre et finitions). Tout reste multiplicatif :
     * chaque effet assombrit ou ravive la couleur de la pièce, sans jamais la mêler de blanc. Les distances sont en u
     * (1 u = 0,226 mm). Finition() = rendu validé.
     */
    data class Finition(
        val code: String = "V0", val titre: String = "Référence",
        val verre: Verre = Verre.DOUX,                                  // matière de base
        val bord: Double = 0.0, val largeurBord: Double = 4.0,           // assombrissement le long des plombs
        val relief: Double = 0.0, val largeurRelief: Double = 2.5,       // bord haut gauche ravivé, bas droit assombri
        val lisere: Double = 0.0,                                        // liseré intérieur très fin (≈ 1 u)
        val profondeur: Double = 0.0,                                    // centre plus clair que les bords, sur ≈ 25 u
        val opale: Double = 0.0, val nuance: Double = 0.0,               // variations très douces de clarté et de teinte
        val ondes: Double = 0.0, val longueurOnde: Double = 7.0,         // fines ondulations de verre soufflé
        val satin: Double = 0.0,                                         // profondeur satinée : bords un peu plus sombres
        val reflet: Double = 0.0,                                        // reflet satiné des pièces d'accent
        val densiteAccent: Double = 1.0,                                 // multiplicateur des effets sur les pièces d'accent
        val tonal: Double = 0.0, val alternance: Double = 0.0,           // dégradé tonal par pièce ; écart entre voisines
        val nacre: Boolean = false,                                      // médaillon : verre intermédiaire nacré
        val epaisseurs: Map<String, Double> = EPAISSEUR,
        val jonctions: Boolean = false, val doubleLigne: Boolean = false,
        val traitsColombe: Boolean = false,                              // hiérarchie des traits de la colombe
        val plafond: Double = 1.02,
        // --- brief « exploration artistique » (17 déc.) : effets de lumière et de surface en clarté OKLab, à saturation
        //     conservée (un rose assombri reste rose, il ne grise pas). Valeurs = variation de clarté OKLab (0,03 = 3 points).
        val lumiereCentre: Double = 0.0, val lumierePeripherie: Double = 0.0,   // lumière construite autour du médaillon
        val degradeDirectionnel: Double = 0.0,                                   // chaque pièce : plus claire côté lumière
        val degradeAnneaux: Double = 0.0,                                        // couronne, bande, archivolte : bord intérieur plus clair
        val velours: Double = 0.0, val largeurVelours: Double = 12.0,            // bords des pièces plus soutenus, en douceur
        val rayons: Double = 0.0, val nbRayons: Int = 32,                        // rayonnement ton sur ton autour du médaillon
        val filet: Double = 0.0, val distanceFilet: Double = 2.6,                // filet intérieur ton sur ton (anneaux, médaillon)
        val filetMedaillonSeul: Boolean = false,
        val chroma: Double = 1.0,                                                // densité chromatique (1,05 = 5 % plus saturé)
        val ombres: Double = 0.0,                                                // pièces superposées : ombre portée fine par niveau
        val ombreColombe: Double = 0.0,                                          // ombre portée fine de la colombe
        val plumage: Double = 1.0,                                               // modelé du plumage (grisaille ×)
        val papier: Double = 0.0,                                                // grain de papier d'art, très fin
        val perles: Boolean = false,                                             // petites perles aux joints de la couronne / archivolte
        val plombsUnis: Boolean = false,                                         // une seule teinte pour tous les plombs de l'architecture
        // --- étape 2 (17 déc.) ---
        val filetsAutour: List<Double> = emptyList(), val forceFiletsAutour: Double = 0.0,  // filets concentriques hors du médaillon (u)
        val couleurPerles: String? = null, val taillePerles: Double = 2.6,       // accents chromatiques aux jonctions
        val chromaAccents: Double = 1.0, val clarteAccents: Double = 0.0,         // présence de la couronne / archivolte
        val gaufrage: Double = 0.0, val largeurGaufrage: Double = 2.2,           // relief imprimé (clarté OKLab, côté lumière / ombre)
        val echellePapier: Double = 0.7,                                         // finesse du grain de papier (u)
        val grisailleColombe: String? = null,                                    // teinte du modelé de la colombe
        val flouOmbreColombe: Double = 2.0,                                      // douceur de l'ombre de la colombe (u)
        // --- étape finale (17 déc. soir) ---
        val forceNacre: Double = 1.0,                                            // contraste du médaillon nacré (1 = intermédiaire d'origine)
        val veloursAccents: Double = 0.0, val largeurVeloursAccents: Double = 4.0, // profondeur des bords des seules pièces d'accent
        val degradeVertical: Map<Int, Double> = emptyMap(),                      // pièce → dégradé vertical (haut clair, bas profond)
        // --- fonds graphiques (17 déc. soir) : motif peint dans les pièces de fond, sous les plombs ---
        val fond: Fond? = null
    )

    /** Contexte géométrique d'une carte, transmis aux motifs de fond (unités de la carte). */
    class Contexte(val architecture: String, val cx: Double, val cy: Double, val rMed: Double, val colombeX: Double = 305.0, val colombeY: Double = 335.0)
    /** Motif de fond : écrit dans `out` la variation de clarté OKLab (out[0]) et le facteur de saturation (out[1]) au point (x, y). */
    fun interface Motif { fun eval(x: Double, y: Double, out: DoubleArray) }
    fun interface FabriqueMotif { fun creer(c: Contexte): Motif }
    /**
     * Fond : motif appliqué pleinement aux pièces extérieures à l'architecture et, atténué (facteur `interieur`), au champ
     * intérieur, où il s'efface encore autour de la colombe sur `respiration` u (zone de respiration).
     */
    class Fond(val fabrique: FabriqueMotif, val interieur: Double = 0.35, val respiration: Double = 140.0)
    /** Pièces de fond : extérieures à l'architecture / champ intérieur. */
    val FOND_EXTERIEUR = mapOf("F1_v3" to setOf(8, 3, 5, 1, 7), "H11A3_A1" to setOf(2, 6, 7))
    val FOND_INTERIEUR = mapOf("F1_v3" to setOf(4, 0), "H11A3_A1" to setOf(1))
    /** Niveaux de superposition (ombres) : 0 = fond, plus haut = plus en avant. */
    private val NIVEAUX = mapOf(
        "H11A3_A1" to mapOf(1 to 0, 2 to 0, 6 to 0, 7 to 0, 15 to 1, 4 to 1, 5 to 1, 9 to 1, 10 to 1, 11 to 1, 12 to 1, 13 to 1, 14 to 1, 8 to 2, 0 to 2, 3 to 2),
        "F1_v3" to mapOf(4 to 0, 0 to 0, 12 to 1, 8 to 1, 3 to 1, 5 to 1, 1 to 1, 7 to 1, 9 to 2, 10 to 2, 11 to 2, 2 to 2, 6 to 2))
    /** Pièces de champ autour du médaillon (rayonnement). */
    private val CHAMP = mapOf("H11A3_A1" to setOf(1, 2), "F1_v3" to setOf(4, 0))
    /** Joints ornés de perles : couronne (H11A3), archivolte (F1). */
    private val PERLES = mapOf("H11A3_A1" to setOf(0, 3, 8), "F1_v3" to setOf(9, 10, 11, 2, 6))

    // ------------------------------------------------------------------ OKLab
    private fun lin(c: Float): Double { val v = c.toDouble(); return if (v <= 0.04045) v / 12.92 else Math.pow((v + 0.055) / 1.055, 2.4) }
    private fun gam(v: Double): Float { val x = if (v <= 0.0031308) 12.92 * v else 1.055 * Math.pow(maxOf(v, 0.0), 1 / 2.4) - 0.055; return x.toFloat().coerceIn(0f, 1f) }
    /** Ajoute dL à la clarté OKLab et multiplie la saturation par cf, teinte conservée. */
    fun ajusterOklab(p: FloatArray, i: Int, dL: Double, cf: Double) {
        val r = lin(p[3 * i]); val g = lin(p[3 * i + 1]); val b = lin(p[3 * i + 2])
        val l = Math.cbrt(0.4122214708 * r + 0.5363325363 * g + 0.0514459929 * b)
        val m = Math.cbrt(0.2119034982 * r + 0.6806995451 * g + 0.1073969566 * b)
        val s = Math.cbrt(0.0883024619 * r + 0.2817188376 * g + 0.6299787005 * b)
        val L = (0.2104542553 * l + 0.7936177850 * m - 0.0040720468 * s + dL).coerceIn(0.0, 0.995)
        val A = (1.9779984951 * l - 2.4285922050 * m + 0.4505937099 * s) * cf
        val B = (0.0259040371 * l + 0.7827717662 * m - 0.8086757660 * s) * cf
        val l2 = L + 0.3963377774 * A + 0.2158037573 * B; val m2 = L - 0.1055613458 * A - 0.0638541728 * B; val s2 = L - 0.0894841775 * A - 1.2914855480 * B
        val l3 = l2 * l2 * l2; val m3 = m2 * m2 * m2; val s3 = s2 * s2 * s2
        p[3 * i] = gam(4.0767416621 * l3 - 3.3077115913 * m3 + 0.2309699292 * s3)
        p[3 * i + 1] = gam(-1.2684380046 * l3 + 2.6097574011 * m3 - 0.3413193965 * s3)
        p[3 * i + 2] = gam(-0.0042119332 * l3 - 0.7034165438 * m3 + 1.7076875770 * s3)
    }
    /** Carte des pièces du dernier verre rendu (identifiant par pixel de la toile ×4, -1 hors pièce). */
    private var idsPieces = IntArray(0)

    // ================================================================== données
    class Piece(val id: Int, val facteur: Double, val contour: DoubleArray)
    class Plomb(val id: String, val rang: String, val a: Int, val b: Int, val points: DoubleArray)
    class Grille(val l: Int, val h: Int, val v: FloatArray)
    class Reseau(val nom: String, val largeur: Double, val hauteur: Double, val pieces: List<Piece>, val plombs: List<Plomb>, val n1: Grille, val n2: Grille)

    private fun points(t: List<String>, i0: Int): Pair<DoubleArray, Int> {
        val n = t[i0].toInt(); return DoubleArray(2 * n) { t[i0 + 1 + it].toDouble() } to i0 + 1 + 2 * n
    }

    fun reseau(nom: String): Reseau {
        var l = 0.0; var h = 0.0; val pcs = mutableListOf<Piece>(); val pls = mutableListOf<Plomb>(); val g = mutableMapOf<String, Grille>()
        for (ligne in FairePartDonnees.architecture(nom).lines()) {
            val t = ligne.trim().split(' '); if (t.size < 2) continue
            when (t[0]) {
                "A" -> { l = t[1].toDouble(); h = t[2].toDouble() }
                "P" -> pcs += Piece(t[1].toInt(), t[2].toDouble(), points(t, 3).first)
                "E" -> {
                    // ancien format (avant le 17 déc. après-midi) : « E id rang n x y… », sans les pièces voisines
                    if (t.size != 6 + 2 * (t.getOrNull(5)?.toIntOrNull() ?: -1)) error("FairePartDonnees.kt n'est pas à jour : remplace-le par la version " +
                            "livrée avec FairePartFinitions.kt (format « E id rang a b n x y… »).")
                    pls += Plomb(t[1], t[2], t[3].toInt(), t[4].toInt(), points(t, 5).first)
                }
                "N1", "N2" -> { val w = t[1].toInt(); val hh = t[2].toInt(); g[t[0]] = Grille(w, hh, FloatArray(w * hh) { t[3 + it].toFloat() }) }
            }
        }
        return Reseau(nom, l, h, pcs, pls, g.getValue("N1"), g.getValue("N2"))
    }

    // ================================================================== verre
    /**
     * Matière du verre.
     *  DOUX          : rendu validé des séries de palettes (lumière douce sur la carte ≤ 2,5 %, texture 1 %,
     *                  variation de 1,2 % par pièce). Presque plat.
     *  ROSACES       : verre des rosaces (Glass.kt, ProceduralGlassSystem, réglages de la recette des rosaces) :
     *                  bord de pièce assombri, texture à deux échelles 0,26, stries de verre laminé 0,28, lumière
     *                  locale 0,22, lumière globale 0,18, opalescence 0,05 ; disque à 0,3 de texture, comme l'hostie de C2.
     *  INTERMEDIAIRE : même verre que les rosaces, réglage « softGlass » de TemplateProgram.kt (texture 0,10,
     *                  stries 0,08, opalescence 0,10).
     *  ADAPTE        : les ingrédients du verre des rosaces (texture à deux échelles, stries, lumière locale et
     *                  globale, opalescence), mais à une échelle fixe sur la carte et non proportionnelle à la taille
     *                  de chaque pièce : le grain garde la même finesse dans une grande pièce que dans une petite.
     *                  Bord assombri sur environ 1 mm le long des plombs, au lieu du halo central des rosaces ; la
     *                  lumière ne dépasse pas la couleur de la pièce de plus de 2 % (pas de blanc brûlé sur les roses pâles).
     */
    enum class Verre(val texture: Double, val stries: Double, val opalescence: Double) {
        DOUX(0.0, 0.0, 0.0), INTERMEDIAIRE(0.10, 0.08, 0.10), ROSACES(0.26, 0.28, 0.05), ADAPTE(0.04, 0.06, 0.05)
    }
    private const val ECHELLE_ADAPTEE = 110.0           // u : taille de « pièce de référence » du grain (≈ 25 mm)
    private const val BORD_ADAPTE = 0.07; private const val LARGEUR_BORD = 4.0   // assombrissement au plomb, sur ≈ 4 u (0,9 mm)
    private const val LOCALE_ADAPTEE = 0.05; private const val GLOBALE_ADAPTEE = 0.10; private const val PLAFOND_ADAPTE = 1.02f

    /** Verre adapté en un point (coordonnées en u ; d = distance au bord de la pièce en u). */
    private fun lumiereAdaptee(px: Double, py: Double, cgx: Double, cgy: Double, d: Double, opal: Float, ts: Float): Float {
        val ln = hypot(-0.35, -1.0); val lx = -0.35 / ln; val ly = -1.0 / ln
        val u = (px / ECHELLE_ADAPTEE).toFloat(); val w = (py / ECHELLE_ADAPTEE).toFloat()
        var light = (1.0 - BORD_ADAPTE * exp(-d / LARGEUR_BORD) + (((px - cgx) * lx + (py - cgy) * ly) / ECHELLE_ADAPTEE).coerceIn(-1.0, 1.0) * LOCALE_ADAPTEE).toFloat()
        val nl = bruitValeur(u * 3.5f, w * 3.5f, 127.1f, 311.7f); val nf = bruitValeur(u * 13f, w * 13f, 269.5f, 183.3f)
        var mat = nl * 0.6f + nf * 0.4f - 0.5f
        mat = kotlin.math.sign(mat) * Math.pow(kotlin.math.abs(mat).toDouble(), 0.60).toFloat()
        light *= 1f + mat * Verre.ADAPTE.texture.toFloat() * ts
        val c = kotlin.math.cos(ANGLE_STRIES).toFloat(); val s = kotlin.math.sin(ANGLE_STRIES).toFloat()
        val sn = bruitValeur((u * c - w * s) * 9f, (u * s + w * c) * 0.15f * 9f, 91.7f, 143.3f)
        light *= 1f + (sn - 0.5f) * Verre.ADAPTE.stries.toFloat() * ts
        val gx = (px / CARTE).toFloat(); val gy = (py / CARTE).toFloat()
        val gn = bruitValeur(gx * 2.5f, gy * 2.5f, 127.1f, 311.7f)
        light *= 1f + (((gx - 0.5f) * lx + (gy - 0.5f) * ly).toFloat() * 0.7f + (gn - 0.5f) * 0.6f) * GLOBALE_ADAPTEE.toFloat()
        light *= 1f + opal * Verre.ADAPTE.opalescence.toFloat() * 0.6f
        return minOf(light, PLAFOND_ADAPTE)
    }
    private const val ANGLE_STRIES = 0.6; private const val LUMIERE_LOCALE = 0.22; private const val LUMIERE_GLOBALE = 0.18
    private const val TEXTURE_HOSTIE = 0.3

    // fonctions du shader de Glass.kt, calculées en flottants 32 bits comme sur la carte graphique
    private fun fract(x: Float) = x - floor(x)
    private fun hache(cx: Float, cy: Float, a: Float, b: Float) = fract(kotlin.math.sin(cx * a + cy * b) * 43758.5453f)
    private fun bruitValeur(px: Float, py: Float, a: Float, b: Float): Float {
        val cx = floor(px); val cy = floor(py); var fx = px - cx; var fy = py - cy
        fx = fx * fx * (3f - 2f * fx); fy = fy * fy * (3f - 2f * fy)
        val h00 = hache(cx, cy, a, b); val h10 = hache(cx + 1f, cy, a, b); val h01 = hache(cx, cy + 1f, a, b); val h11 = hache(cx + 1f, cy + 1f, a, b)
        return (h00 + (h10 - h00) * fx) + ((h01 + (h11 - h01) * fx) - (h00 + (h10 - h00) * fx)) * fy
    }
    private fun lisseG(e0: Float, e1: Float, x: Float): Float { val t = ((x - e0) / (e1 - e0)).coerceIn(0f, 1f); return t * t * (3f - 2f * t) }

    /** Lumière du verre des rosaces en un point : uv dans la boîte de la pièce, centre de la pièce dans sa boîte,
     *  position de la pièce sur la carte (0..1), opalescence de la pièce (0..1), échelle de texture. */
    private fun lumiereRosace(v: Verre, u: Float, w: Float, ccx: Float, ccy: Float, gx: Float, gy: Float, opal: Float, ts: Float): Float {
        val ln = hypot(-0.35, -1.0).toFloat(); val lx = -0.35f / ln; val ly = -1.0f / ln
        val d = hypot((u - ccx).toDouble(), (w - ccy).toDouble()).toFloat()
        val field = 1f - lisseG(0.25f, 0.55f, d)
        var light = 0.78f + 0.30f * field + ((u - 0.5f) * lx + (w - 0.5f) * ly) * LUMIERE_LOCALE.toFloat()
        val nl = bruitValeur(u * 3.5f, w * 3.5f, 127.1f, 311.7f); val nf = bruitValeur(u * 13f, w * 13f, 269.5f, 183.3f)
        var mat = nl * 0.6f + nf * 0.4f - 0.5f
        mat = kotlin.math.sign(mat) * Math.pow(kotlin.math.abs(mat).toDouble(), 0.60).toFloat()
        light *= 1f + mat * v.texture.toFloat() * ts
        val c = kotlin.math.cos(ANGLE_STRIES).toFloat(); val s = kotlin.math.sin(ANGLE_STRIES).toFloat()
        val su = u * c - w * s; val sv = (u * s + w * c) * 0.15f
        val sn = bruitValeur(su * 9f, sv * 9f, 91.7f, 143.3f)
        light *= 1f + (sn - 0.5f) * v.stries.toFloat() * ts
        val grad = (gx - 0.5f) * lx + (gy - 0.5f) * ly
        val gn = bruitValeur(gx * 2.5f, gy * 2.5f, 127.1f, 311.7f)
        light *= 1f + (grad * 0.7f + (gn - 0.5f) * 0.6f) * LUMIERE_GLOBALE.toFloat()
        light *= 1f + opal * v.opalescence.toFloat() * 0.6f
        return light
    }

    private fun aireSignee(p: DoubleArray): Double { var a = 0.0; val n = p.size / 2; for (i in 0 until n) { val j = (i + 1) % n; a += p[2 * i] * p[2 * j + 1] - p[2 * j] * p[2 * i + 1] }; return a / 2 }

    /** Centre de gravité (aire) d'un polygone. */
    private fun centroide(p: DoubleArray): DoubleArray {
        var a = 0.0; var cx = 0.0; var cy = 0.0; val n = p.size / 2
        for (i in 0 until n) { val j = (i + 1) % n; val cr = p[2 * i] * p[2 * j + 1] - p[2 * j] * p[2 * i + 1]; a += cr; cx += (p[2 * i] + p[2 * j]) * cr; cy += (p[2 * i + 1] + p[2 * j + 1]) * cr }
        return doubleArrayOf(cx / (3 * a), cy / (3 * a))
    }

    /** peindre23._bruit : grille aléatoire agrandie (bicubique), floutée, normalisée sur [0, 1]. */
    private fun bruit(g: Grille, l: Int, h: Int, flou: Double): FloatArray {
        val a = FairePartOutils.reechantillonner(g.v, 1, 0, 0, g.l, g.h, g.l, g.h, l, h, FairePartOutils.BICUBIQUE)
        val b = FairePartOutils.flouPillow(a, l, h, flou)
        val mn = b.min(); val mx = b.max(); val e = max(mx - mn, 1e-6f * 255f)
        return FloatArray(b.size) { (b[it] - mn) / e }
    }

    /** Deux groupes de pièces voisines (+1 / -1), pour écarter légèrement la clarté de deux pièces adjacentes. */
    private fun alternance(r: Reseau): Map<Int, Int> {
        val vois = mutableMapOf<Int, MutableSet<Int>>()
        for (p in r.plombs) if (p.a >= 0 && p.b >= 0) { vois.getOrPut(p.a) { mutableSetOf() } += p.b; vois.getOrPut(p.b) { mutableSetOf() } += p.a }
        val s = mutableMapOf<Int, Int>()
        for (pc in r.pieces.sortedBy { it.id }) if (pc.id !in s) {
            s[pc.id] = 1; val file = ArrayDeque(listOf(pc.id))
            while (file.isNotEmpty()) { val a = file.removeFirst(); for (b in vois[a].orEmpty()) if (b !in s) { s[b] = -s.getValue(a); file += b } }
        }
        return s
    }

    /** Verre seul (sans plombs), toile ×4 de la carte rognée, quantifiée sur 8 bits. */
    fun verre(r: Reseau, recette: FairePartRecettes.Recette, fin: Finition = Finition()): Toile {
        val matiere = fin.verre
        val l = (r.largeur * S).toInt(); val h = (r.hauteur * S).toInt()
        val b1 = bruit(r.n1, l, h, 18.0); val b2 = bruit(r.n2, l, h, 3.0)
        val t = Toile(l, h)
        val med = MEDAILLON[r.nom]
        val opal = java.util.Random(123)                   // opalescence par pièce (verre des rosaces), déterministe
        val signe = alternance(r)
        val acc = ACCENTS.getValue(r.nom)
        val ln = hypot(0.35, 1.0); val lx = -0.35 / ln; val ly = -1.0 / ln   // direction vers la lumière (haut gauche)
        idsPieces = IntArray(l * h) { -1 }
        val medPc = r.pieces.first { it.id == med }; val cm = centroide(medPc.contour)
        val rMed = sqrt(kotlin.math.abs(aireSignee(medPc.contour)) / Math.PI)
        val oklabActif = fin.lumiereCentre != 0.0 || fin.lumierePeripherie != 0.0 || fin.degradeDirectionnel != 0.0 || fin.degradeAnneaux != 0.0 ||
                fin.velours != 0.0 || fin.rayons != 0.0 || fin.filet != 0.0 || fin.chroma != 1.0 || fin.forceFiletsAutour != 0.0 ||
                fin.chromaAccents != 1.0 || fin.clarteAccents != 0.0 || fin.gaufrage != 0.0 || fin.veloursAccents != 0.0 || fin.degradeVertical.isNotEmpty() || fin.fond != null
        val champ = CHAMP.getValue(r.nom)
        val motif = fin.fond?.fabrique?.creer(Contexte(r.nom, cm[0], cm[1], rMed)); val sortie = DoubleArray(2)
        val fondExt = FOND_EXTERIEUR.getValue(r.nom); val fondInt = FOND_INTERIEUR.getValue(r.nom)
        val effets = fin.veloursAccents > 0 || fin.gaufrage > 0 || fin.velours > 0 || fin.filet > 0 || fin.bord > 0 || fin.relief > 0 || fin.lisere > 0 || fin.profondeur > 0 || fin.satin > 0 || fin.reflet > 0 || fin.tonal > 0
        for (pc in r.pieces) {
            val opalPiece = opal.nextFloat()
            val teinte = recette.pieces[pc.id] ?: error("Pas de couleur pour la pièce ${pc.id} de ${r.nom}")
            val haut = FairePartOutils.rvb(teinte.haut); val bas = FairePartOutils.rvb(teinte.bas)
            var ymin = Double.MAX_VALUE; var ymax = -Double.MAX_VALUE; var xmin = Double.MAX_VALUE; var xmax = -Double.MAX_VALUE
            for (i in pc.contour.indices step 2) { xmin = min(xmin, pc.contour[i]); xmax = max(xmax, pc.contour[i]); ymin = min(ymin, pc.contour[i + 1]); ymax = max(ymax, pc.contour[i + 1]) }
            val x0 = max((xmin * S).toInt() - 2, 0); val y0 = max((ymin * S).toInt() - 2, 0)
            val x1 = min((xmax * S).toInt() + 3, l); val y1 = min((ymax * S).toInt() + 3, h)
            val m = FairePartOutils.masque(FairePartOutils.polygone(pc.contour, S), x0, y0, x1 - x0, y1 - y0)
            val dist = if (matiere == Verre.ADAPTE || effets) FairePartOutils.distance(m, x1 - x0, y1 - y0) else null
            val dmax = dist?.maxOrNull()?.let { it / S } ?: 1.0
            // distance adoucie (σ = 1,5 u) pour les effets de volume : sans elle, la ligne médiane des pièces étroites
            // (clé, bande) apparaît comme une arête de biseau
            val doux = if (dist != null && (fin.relief > 0 || fin.reflet > 0 || fin.satin > 0 || fin.profondeur > 0 || fin.velours > 0 || fin.gaufrage > 0 || fin.veloursAccents > 0))
                FairePartOutils.flouGaussien(dist, x1 - x0, y1 - y0, 1.5 * S).also { a -> for (q in a.indices) if (!m[q]) a[q] = 0f } else dist
            val k = if (pc.id in acc) fin.densiteAccent else 1.0
            val angle = 0.6 + 0.5 * (((pc.id * 7919) % 101) / 100.0 - 0.5)          // sens des ondulations propre à la pièce
            val ca = kotlin.math.cos(angle); val sa = kotlin.math.sin(angle)
            // anneaux : étendue radiale de la pièce autour du centre du médaillon
            var rmin = Double.MAX_VALUE; var rmax = 0.0
            for (q in pc.contour.indices step 2) { val rr = hypot(pc.contour[q] - cm[0], pc.contour[q + 1] - cm[1]); rmin = min(rmin, rr); rmax = max(rmax, rr) }
            val tex = if (pc.id == med) 0.003 else 0.010
            val cg = centroide(pc.contour); val bw = xmax - xmin; val bh = ymax - ymin
            val ccx = ((cg[0] - xmin) / bw).toFloat(); val ccy = ((cg[1] - ymin) / bh).toFloat()
            val gx = (cg[0] / r.largeur).toFloat(); val gy = (cg[1] / r.hauteur).toFloat(); val ts = if (pc.id == med) TEXTURE_HOSTIE.toFloat() else 1f
            for (y in y0 until y1) {
                val tt = ((y / S - ymin) / max(ymax - ymin, 1e-6)).coerceIn(0.0, 1.0).toFloat()
                for (x in x0 until x1) if (m[(y - y0) * (x1 - x0) + x - x0]) {
                    val i = y * l + x
                    val base = if (matiere == Verre.DOUX) {
                        val lum = 1.0 - 0.025 * ((x / S * 0.6 + y / S * 0.8) / (624 * 0.6 + 873.6 * 0.8)).coerceIn(0.0, 1.0)
                        val n = 0.65 * b1[i] + 0.35 * b2[i]
                        (lum * (1 - tex * n) * pc.facteur).toFloat()
                    } else if (matiere == Verre.ADAPTE) lumiereAdaptee(x / S, y / S, cg[0], cg[1], dist!![(y - y0) * (x1 - x0) + x - x0] / S, opalPiece, ts)
                    else lumiereRosace(matiere, ((x / S - xmin) / bw).toFloat(), ((y / S - ymin) / bh).toFloat(), ccx, ccy, gx, gy, opalPiece, ts)
                    val px = x / S; val py = y / S
                    var f = base.toDouble(); val nuances = FloatArray(3) { 1f }
                    if (pc.id == med && fin.nacre) {
                        f = 1 + fin.forceNacre * (lumiereRosace(Verre.INTERMEDIAIRE, ((px - xmin) / bw).toFloat(), ((py - ymin) / bh).toFloat(), ccx, ccy, gx, gy, opalPiece, TEXTURE_HOSTIE.toFloat()).toDouble() - 1)
                    } else {
                        val j = (y - y0) * (x1 - x0) + x - x0
                        val d = (dist?.get(j) ?: 0f) / S
                        val dl = (doux?.get(j) ?: 0f) / S
                        if (doux != null && (fin.relief > 0 || fin.reflet > 0)) {
                            val w = x1 - x0
                            val gxd = (if (x + 2 < x1) doux[j + 2] else doux[j]) - (if (x - 2 >= x0) doux[j - 2] else doux[j])
                            val gyd = (if (y + 2 < y1) doux[j + 2 * w] else doux[j]) - (if (y - 2 >= y0) doux[j - 2 * w] else doux[j])
                            val gn = hypot(gxd.toDouble(), gyd.toDouble())
                            val g = if (gn > 1e-6) -(gxd * lx + gyd * ly) / gn else 0.0        // > 0 : bord tourné vers la lumière
                            if (fin.relief > 0) f *= 1 + fin.relief * k * exp(-d / fin.largeurRelief) * g
                            if (fin.reflet > 0 && pc.id in acc) f *= 1 + fin.reflet * exp(-dl / 6.0) * (if (g > 0) g else 0.0)
                        }
                        if (fin.bord > 0) f *= 1 - fin.bord * exp(-d / fin.largeurBord)
                        if (fin.lisere > 0) f *= 1 - fin.lisere * exp(-d / 1.0)
                        if (fin.profondeur > 0) f *= 1 - fin.profondeur * k * (1 - lisse(dl, 0.0, 25.0))
                        if (fin.satin > 0) f *= 1 - fin.satin * k * (1 - lisse(dl / dmax, 0.0, 0.6))
                        if (fin.tonal > 0) f *= 1 + fin.tonal * (((px - cg[0]) * lx + (py - cg[1]) * ly) / (2 * dmax)).coerceIn(-1.0, 1.0)
                        if (fin.alternance > 0) f *= 1 + fin.alternance * signe.getValue(pc.id)
                        if (fin.opale > 0) {
                            val n = 0.65 * bruitValeur((px / 80).toFloat(), (py / 80).toFloat(), 127.1f, 311.7f) + 0.35 * bruitValeur((px / 35).toFloat(), (py / 35).toFloat(), 269.5f, 183.3f) - 0.5
                            f *= 1 + 2 * fin.opale * k * n
                        }
                        if (fin.nuance > 0) {
                            val n = (bruitValeur((px / 60 + 17).toFloat(), (py / 60 + 5).toFloat(), 91.7f, 143.3f) - 0.5) * 2 * fin.nuance * k
                            nuances[0] = (1 + 0.6 * n).toFloat(); nuances[1] = (1 - 0.15 * n).toFloat(); nuances[2] = (1 - 0.5 * n).toFloat()
                        }
                        if (fin.ondes > 0) {
                            val warp = 9.0 * (bruitValeur((px / 40).toFloat(), (py / 40).toFloat(), 127.1f, 311.7f) - 0.5) * 2
                            val s0 = px * ca + py * sa + warp
                            val env = 0.6 + 0.4 * bruitValeur((px / 25 + 3).toFloat(), (py / 25 + 9).toFloat(), 269.5f, 183.3f)
                            f *= 1 + fin.ondes * k * kotlin.math.sin(2 * Math.PI * s0 / fin.longueurOnde) * env
                        }
                    }
                    f = minOf(f, fin.plafond)
                    for (c in 0..2) t.p[3 * i + c] = ((haut[c] * (1 - tt) + bas[c] * tt) * f * nuances[c]).toFloat().coerceIn(0f, 1f)
                    idsPieces[i] = pc.id
                    if (oklabActif) {
                        val j = (y - y0) * (x1 - x0) + x - x0
                        val d = (dist?.get(j) ?: 0f) / S; val dl = (doux?.get(j) ?: 0f) / S
                        val rr = hypot(px - cm[0], py - cm[1])
                        var dL = 0.0; var cf = 1.0; var filets = 0.0      // intensité des filets : assombris ET plus saturés (rose, pas gris)
                        if (fin.filet != 0.0 && (pc.id == med || (!fin.filetMedaillonSeul && pc.id in acc))) {
                            val iF = exp(-((d - fin.distanceFilet) / 0.45).let { it * it }); dL -= fin.filet * iF; filets += iF
                        }
                        if (fin.gaufrage != 0.0 && doux != null) {
                            // relief imprimé : bord tourné vers la lumière éclairci, bord opposé assombri (clarté seule)
                            val w = x1 - x0
                            val gxd = (if (x + 2 < x1) doux[j + 2] else doux[j]) - (if (x - 2 >= x0) doux[j - 2] else doux[j])
                            val gyd = (if (y + 2 < y1) doux[j + 2 * w] else doux[j]) - (if (y - 2 >= y0) doux[j - 2 * w] else doux[j])
                            val gn = hypot(gxd.toDouble(), gyd.toDouble())
                            if (gn > 1e-6) dL += fin.gaufrage * (-(gxd * lx + gyd * ly) / gn) * exp(-dl / fin.largeurGaufrage)
                        }
                        if (pc.id != med) {
                            cf = fin.chroma
                            if (pc.id in acc) { cf *= fin.chromaAccents; dL += fin.clarteAccents }
                            if (pc.id !in acc) for (dd in fin.filetsAutour) { val iF = exp(-((rr - rMed - dd) / 0.4).let { it * it }); dL -= fin.forceFiletsAutour * iF; filets += iF }
                            dL += fin.lumiereCentre * (1 - lisse(rr, rMed, rMed + 160)) + fin.lumierePeripherie * lisse(rr, rMed + 40, 470.0)
                            if (fin.degradeDirectionnel != 0.0 && pc.id !in acc)
                                dL += fin.degradeDirectionnel * (((px - cg[0]) * lx + (py - cg[1]) * ly) / max(2 * dmax, 30.0)).coerceIn(-1.0, 1.0)
                            if (fin.degradeAnneaux != 0.0 && pc.id in acc) dL += fin.degradeAnneaux * (0.5 - ((rr - rmin) / max(rmax - rmin, 1.0)).coerceIn(0.0, 1.0)) * 2
                            if (fin.velours != 0.0) dL -= fin.velours * (1 - lisse(dl, 0.0, fin.largeurVelours))
                            if (fin.veloursAccents != 0.0 && pc.id in acc) dL -= fin.veloursAccents * (1 - lisse(dl, 0.0, fin.largeurVeloursAccents))
                            fin.degradeVertical[pc.id]?.let { a -> dL -= a * (((py - ymin) / max(ymax - ymin, 1.0)).coerceIn(0.0, 1.0) - 0.5) * 2 }
                            if (motif != null && (pc.id in fondExt || pc.id in fondInt)) {
                                val fo = fin.fond!!
                                val w = if (pc.id in fondExt) 1.0 else fo.interieur * lisse(hypot(px - 305.0, (py - 335.0) * 1.15), 90.0, 90.0 + fo.respiration)
                                if (w > 0.001) { motif.eval(px, py, sortie); dL += w * sortie[0]; cf *= 1 + w * (sortie[1] - 1) }
                            }
                            if (fin.rayons != 0.0 && pc.id in champ) {
                                val th = kotlin.math.atan2(py - cm[1], px - cm[0])
                                val ray = kotlin.math.cos(fin.nbRayons * th)
                                val fade = lisse(rr, rMed + 4, rMed + 40) * (1 - lisse(rr, rMed + 120, rMed + 300))
                                dL += fin.rayons * fade * (if (ray > 0) ray * ray else -0.5 * ray * ray)
                            }
                        }
                        cf *= 1 + 0.5 * minOf(filets, 1.0)          // légèrement plus dense, sans virer au rose vif
                        if (dL != 0.0 || cf != 1.0) ajusterOklab(t.p, i, dL, cf)
                    }
                }
            }
        }
        t.quantifier(); return t
    }

    // ================================================================== fond perdu et plombs
    /** Toile avec fond perdu : bords du verre recopiés vers l'extérieur (np.pad mode "edge"). */
    private fun fondPerdu(t: Toile, b: Int): Toile {
        val l = t.l + 2 * b; val h = t.h + 2 * b; val o = Toile(l, h)
        for (y in 0 until h) for (x in 0 until l) {
            val sx = (x - b).coerceIn(0, t.l - 1); val sy = (y - b).coerceIn(0, t.h - 1)
            for (k in 0..2) o.p[3 * (y * l + x) + k] = t.p[3 * (sy * t.l + sx) + k]
        }
        return o
    }

    private fun plombs(t: Toile, r: Reseau, recette: FairePartRecettes.Recette, decalage: Double, fin: Finition = Finition()) {
        val couleur = if (fin.plombsUnis) mapOf("principal" to recette.plombPrincipal, "secondaire" to recette.plombPrincipal, "contour" to recette.plombPrincipal)
        else mapOf("principal" to recette.plombPrincipal, "secondaire" to recette.plombJoints, "contour" to recette.plombContour)
        fun ep(rang: String) = (fin.epaisseurs.getValue(rang) * S).roundToInt().coerceAtLeast(1)
        for (rang in listOf("secondaire", "principal", "contour")) for (pl in r.plombs.filter { it.rang == rang }) {
            val p = pl.points.toMutableList()
            fun prolonger(debut: Boolean) {          // plomb qui touche le bord : prolongé de 4 mm + 4 u dans le fond perdu
                val n = p.size / 2; val (i, j) = if (debut) 0 to 1 else n - 1 to n - 2
                val px = p[2 * i]; val py = p[2 * i + 1]
                if (minOf(px, py, CARTE - px, CARTE - py) < 0.5) {
                    var vx = px - p[2 * j]; var vy = py - p[2 * j + 1]; val nn = hypot(vx, vy).let { if (it == 0.0) 1.0 else it }
                    vx /= nn; vy /= nn; val qx = px + vx * (FOND_PERDU + 4); val qy = py + vy * (FOND_PERDU + 4)
                    if (debut) { p.add(0, qy); p.add(0, qx) } else { p.add(qx); p.add(qy) }
                }
            }
            prolonger(true); prolonger(false)
            FairePartOutils.peindre(t, FairePartOutils.trait(p.toDoubleArray(), ep(rang), S, decalage * S, decalage * S), FairePartOutils.rvb(couleur.getValue(rang)))
        }
        if (fin.jonctions) {
            // jonctions : là où deux plombs de même rang et de même épaisseur se prolongent, un disque de leur épaisseur
            // ferme l'encoche laissée par leurs extrémités franches ; un plomb plus épais qui aboutit sur un plus fin
            // n'en reçoit pas (pas de surépaisseur de l'autre côté du plomb fin).
            val sommets = mutableMapOf<Pair<Long, Long>, MutableList<Pair<String, DoubleArray>>>()
            for (pl in r.plombs) for (bout in listOf(0, pl.points.size / 2 - 1)) {
                val x = pl.points[2 * bout]; val y = pl.points[2 * bout + 1]
                if (minOf(x, y, CARTE - x, CARTE - y) < 0.5) continue
                sommets.getOrPut((x * 100).roundToLong() to (y * 100).roundToLong()) { mutableListOf() } += pl.rang to doubleArrayOf(x, y)
            }
            for ((_, inc) in sommets) {
                if (inc.size < 2) continue
                val tri = inc.sortedByDescending { fin.epaisseurs.getValue(it.first) }
                if (tri[0].first != tri[1].first) continue
                val w = ep(tri[0].first).toDouble(); val (x, y) = tri[0].second
                val cx = ((x + decalage) * S).toInt() + (if (w.toInt() % 2 == 0) 0.5 else 0.0); val cy = ((y + decalage) * S).toInt() + (if (w.toInt() % 2 == 0) 0.5 else 0.0)
                FairePartOutils.peindre(t, Ellipse2D.Double(cx - w / 2, cy - w / 2, w, w), FairePartOutils.rvb(couleur.getValue(tri[0].first)))
            }
        }
        if (fin.perles) {
            // perles : petits disques aux deux bouts des joints de la couronne (H11A3) ou de l'archivolte (F1)
            val pp = PERLES.getValue(r.nom); val w = fin.taillePerles * S
            for (pl in r.plombs) if (pl.rang == "secondaire" && pl.a in pp && pl.b in pp) for (bout in listOf(0, pl.points.size / 2 - 1)) {
                val cx = (pl.points[2 * bout] + decalage) * S; val cy = (pl.points[2 * bout + 1] + decalage) * S
                FairePartOutils.peindre(t, Ellipse2D.Double(cx - w / 2, cy - w / 2, w, w), FairePartOutils.rvb(fin.couleurPerles ?: couleur.getValue("principal")))
            }
        }
        if (fin.doubleLigne) {
            // double filet très fin, à 2,4 u à l'extérieur de la couronne (H11A3) ou de l'archivolte (F1), raccourci aux bouts
            val (dedans, dehors) = DOUBLE.getValue(r.nom)
            val contours = r.pieces.associate { it.id to it.contour }
            val retenus = r.plombs.filter { (it.a in dedans && it.b in dehors) || (it.b in dedans && it.a in dehors) }
            fun cle(x: Double, y: Double) = (x * 100).roundToLong() to (y * 100).roundToLong()
            val bouts = retenus.flatMap { val q = it.points; listOf(cle(q[0], q[1]), cle(q[q.size - 2], q[q.size - 1])) }.groupingBy { it }.eachCount()
            for (pl in retenus) {
                val autre = if (pl.a in dehors) pl.a else pl.b
                val q = pl.points; val n = q.size / 2; if (n < 2) continue
                val m = n / 2; val tx = q[2 * min(m + 1, n - 1)] - q[2 * max(m - 1, 0)]; val ty = q[2 * min(m + 1, n - 1) + 1] - q[2 * max(m - 1, 0) + 1]
                val tn = hypot(tx, ty); var sgn = 1.0
                if (!dansPolygone(q[2 * m] - ty / tn * 2.4, q[2 * m + 1] + tx / tn * 2.4, contours.getValue(autre))) sgn = -1.0
                // on ne raccourcit que les bouts libres (pas ceux qui rejoignent un autre plomb doublé : filet continu)
                val coupeDebut = if (bouts.getValue(cle(q[0], q[1])) > 1) 0.0 else 3.5
                val coupeFin = if (bouts.getValue(cle(q[2 * n - 2], q[2 * n - 1])) > 1) 0.0 else 3.5
                val off = mutableListOf<Double>(); var long = 0.0; val longs = DoubleArray(n)
                for (i in 1 until n) { long += hypot(q[2 * i] - q[2 * i - 2], q[2 * i + 1] - q[2 * i - 1]); longs[i] = long }
                for (i in 0 until n) {
                    if (longs[i] < coupeDebut || longs[i] > long - coupeFin) continue
                    val a = max(i - 1, 0); val b = min(i + 1, n - 1)
                    val dx = q[2 * b] - q[2 * a]; val dy = q[2 * b + 1] - q[2 * a + 1]; val dn = hypot(dx, dy)
                    off += q[2 * i] - sgn * dy / dn * 2.4; off += q[2 * i + 1] + sgn * dx / dn * 2.4
                }
                if (off.size >= 4) FairePartOutils.peindre(t, FairePartOutils.trait(off.toDoubleArray(), (0.5 * S).roundToInt(), S, decalage * S, decalage * S), FairePartOutils.rvb(recette.plombJoints))
            }
        }
    }

    private fun dansPolygone(x: Double, y: Double, p: DoubleArray): Boolean {
        var dedans = false; val n = p.size / 2; var j = n - 1
        for (i in 0 until n) {
            val xi = p[2 * i]; val yi = p[2 * i + 1]; val xj = p[2 * j]; val yj = p[2 * j + 1]
            if ((yi > y) != (yj > y) && x < (xj - xi) * (y - yi) / (yj - yi) + xi) dedans = !dedans
            j = i
        }
        return dedans
    }

    // ================================================================== colombe
    private data class PieceColombe(val role: String, val contour: DoubleArray, val trous: List<DoubleArray>)
    private class Feuille(val couleur: String, val a0x: Double, val a0y: Double, val a1x: Double, val a1y: Double, val contour: DoubleArray)
    private class Colombe(val pieces: List<PieceColombe>, val groupes: List<DoubleArray>, val silhouette: DoubleArray, val masqueCollage: DoubleArray, val feuilles: List<Feuille>,
                          val tige: DoubleArray, val bouts: List<DoubleArray>, val bec: DoubleArray, val off: DoubleArray, val pointe: DoubleArray)

    private fun lireColombe(): Colombe {
        val grp = mutableListOf<DoubleArray>()
        val pcs = mutableListOf<PieceColombe>(); val fs = mutableListOf<Feuille>(); val bouts = mutableListOf<DoubleArray>()
        var sil = DoubleArray(0); var msk = DoubleArray(0); var tige = DoubleArray(0); var bec = DoubleArray(0); var off = DoubleArray(0); var tip = DoubleArray(0)
        for (ligne in FairePartDonnees.colombe().lines()) {
            val t = ligne.trim().split(' '); if (t.size < 2) continue
            when (t[0]) {
                "D" -> { var (ext, i) = points(t, 2); val trous = mutableListOf<DoubleArray>()
                    while (i < t.size && t[i] == "|") { val (h, j) = points(t, i + 1); trous += h; i = j }
                    pcs += PieceColombe(t[1], ext, trous) }
                "S" -> sil = points(t, 1).first
                "G" -> grp += points(t, 2).first
                "M" -> msk = points(t, 1).first
                "F" -> fs += Feuille(t[1], t[2].toDouble(), t[3].toDouble(), t[4].toDouble(), t[5].toDouble(), points(t, 6).first)
                "R" -> tige = points(t, 1).first
                "C" -> bouts += doubleArrayOf(t[1].toDouble(), t[2].toDouble(), t[3].toDouble())
                "B" -> bec = points(t, 1).first
                "O" -> { off = doubleArrayOf(t[1].toDouble(), t[2].toDouble()); tip = doubleArrayOf(t[3].toDouble(), t[4].toDouble()) }
            }
        }
        return Colombe(pcs, grp, sil, msk, fs, tige, bouts, bec, off, tip)
    }

    // matière V4 corrigée (matiere_finale.pkl)
    private val BASE = mapOf("body" to "#FFFCF8", "wing" to "#FFFCF8", "covert" to "#FCF8F4", "band" to "#FFFDFA", "wingFar" to "#F5F0EA",
        "tail" to "#FFFCF8", "beak" to "#E9B39F", "eye" to "#33241F")
    private val ALT = listOf("#FFFCF8", "#F8F5F1", "#F5EEE9")
    private const val TEINTE_GRISAILLE = "#DAD1C8"
    private const val QUEUE_BASE = "#FCFBF8"; private const val QUEUE_GRISAILLE = "#DCD8D3"
    private const val PLUME = 0.55; private const val BORD = 0.40; private const val CORPS = 0.55; private const val JONCTION = 0.55
    private const val LUMIERE = 0.05; private const val TEXTURE = 0.008; private const val LONG_BASE = 0.50; private const val LARG_BORD = 1.8
    private const val BOOST_REMIGES = 1.35
    private const val PLOMB_COLOMBE = "#6E5755"

    private fun lisse(x: Double, a: Double, b: Double): Double { val t = ((x - a) / (b - a)).coerceIn(0.0, 1.0); return t * t * (3 - 2 * t) }

    /** matiere.render : la colombe seule, dans sa vignette (516 × 420 u), à S = 4. */
    private fun vignette(c: Colombe, traits: Boolean, plumage: Double = 1.0, grisaille: String = TEINTE_GRISAILLE): Toile {
        val l = (516 * S).toInt(); val h = (420 * S).toInt()
        val t = Toile(l, h, FairePartOutils.rvb("#EAE5E0"))
        val lumX = -1.0 / hypot(1.0, 1.15); val lumY = -1.15 / hypot(1.0, 1.15)     // direction vers la lumière (haut gauche)
        val tint = FairePartOutils.rvb(grisaille)
        fun forme(p: PieceColombe) = FairePartOutils.polygone(p.contour, S, trous = p.trous)
        // distance à l'aile (union des rémiges, couvertures et bande)
        val aile = BooleanArray(l * h)
        for (p in c.pieces) if (p.role in setOf("wing", "covert", "band")) {
            val m = FairePartOutils.masque(forme(p), 0, 0, l, h); for (i in m.indices) if (m[i]) aile[i] = true
        }
        val distAile = FairePartOutils.distance(BooleanArray(l * h) { !aile[it] }, l, h)
        val plein = BooleanArray(l * h); var kAlt = 0
        for (p in c.pieces) {
            val bb = forme(p).bounds2D
            val x0 = max(floor(bb.minX).toInt() - 3, 0); val y0 = max(floor(bb.minY).toInt() - 3, 0)
            val x1 = min(floor(bb.maxX).toInt() + 4, l); val y1 = min(floor(bb.maxY).toInt() + 4, h); val bl = x1 - x0; val bh = y1 - y0
            val m = FairePartOutils.masque(forme(p), x0, y0, bl, bh)
            if (m.none { it }) continue
            var base = FairePartOutils.rvb(BASE.getValue(p.role)); var tintP = tint
            if (p.role in setOf("wing", "covert", "tail", "band")) {
                val a = FairePartOutils.rvb(ALT[kAlt % ALT.size]); val ref = FairePartOutils.rvb("#FFFCF8")
                base = FloatArray(3) { base[it] * a[it] / ref[it] }; kAlt++
            }
            if (p.role == "tail") { base = FairePartOutils.rvb(QUEUE_BASE); tintP = FairePartOutils.rvb(QUEUE_GRISAILLE) }
            val dBord = FairePartOutils.distance(m, bl, bh)
            val s = DoubleArray(bl * bh)
            when (p.role) {
                "wing", "covert", "tail", "wingFar", "band" -> {
                    // axe principal de la plume ; base = extrémité la plus proche du corps
                    var n = 0; var mx = 0.0; var my = 0.0
                    for (y in 0 until bh) for (x in 0 until bl) if (m[y * bl + x]) { n++; mx += (x + x0) / S; my += (y + y0) / S }
                    mx /= n; my /= n
                    var sxx = 0.0; var sxy = 0.0; var syy = 0.0
                    for (y in 0 until bh) for (x in 0 until bl) if (m[y * bl + x]) { val dx = (x + x0) / S - mx; val dy = (y + y0) / S - my; sxx += dx * dx; sxy += dx * dy; syy += dy * dy }
                    val tr = sxx + syy; val det = sxx * syy - sxy * sxy; val lam = tr / 2 + sqrt(max(tr * tr / 4 - det, 0.0))
                    var ux = if (abs2(sxy) > 1e-12) lam - syy else if (sxx >= syy) 1.0 else 0.0
                    var uy = if (abs2(sxy) > 1e-12) sxy else if (sxx >= syy) 0.0 else 1.0
                    val nu = hypot(ux, uy); ux /= nu; uy /= nu
                    var t0 = Double.MAX_VALUE; var t1 = -Double.MAX_VALUE
                    for (y in 0 until bh) for (x in 0 until bl) if (m[y * bl + x]) { val tt = ((x + x0) / S - mx) * ux + ((y + y0) / S - my) * uy; t0 = min(t0, tt); t1 = max(t1, tt) }
                    val sens = if ((335.0 - mx) * ux + (225.0 - my) * uy < 0) -1.0 else 1.0
                    if (sens < 0) { val a = t0; t0 = -t1; t1 = -a }
                    val boost = when (p.role) { "wing" -> BOOST_REMIGES; "covert", "band" -> 0.6; else -> 1.0 }
                    for (y in 0 until bh) for (x in 0 until bl) if (m[y * bl + x]) {
                        val tt = sens * (((x + x0) / S - mx) * ux + ((y + y0) / S - my) * uy)
                        val tn = (t1 - tt) / (t1 - t0 + 1e-6)
                        val fb = PLUME * boost * (1 - lisse(tn, 0.0, LONG_BASE))
                        val fe = BORD * exp(-(dBord[y * bl + x] / S) / LARG_BORD) * (0.5 + 0.5 * (1 - tn))
                        var v = (fb + fe).coerceIn(0.0, 1.0)
                        if (p.role == "wingFar") v = (v + 0.04).coerceIn(0.0, 1.0)
                        s[y * bl + x] = v
                    }
                }
                "body" -> for (y in 0 until bh) for (x in 0 until bl) if (m[y * bl + x]) {
                    val px = (x + x0) / S; val py = (y + y0) / S
                    val proj = ((px - 330.0) * -lumX + (py - 200.0) * -lumY) / 110.0
                    val sb = CORPS * lisse(proj, -0.1, 1.1)
                    val sj = JONCTION * exp(-(distAile[(y + y0) * l + x + x0] / S) / 7.0)
                    val sh = 0.35 * CORPS * exp(-((px - 372) * (px - 372) + (py - 140) * (py - 140)) / (2 * 14.0 * 14.0))
                    s[y * bl + x] = (sb + sj + sh).coerceIn(0.0, 1.0)
                }
                "beak" -> for (y in 0 until bh) for (x in 0 until bl) if (m[y * bl + x]) s[y * bl + x] = 0.35 * lisse((y + y0) / S, 128.0, 134.0)
            }
            for (y in 0 until bh) for (x in 0 until bl) if (m[y * bl + x]) {
                val i = (y + y0) * l + x + x0; plein[i] = true; val v = (s[y * bl + x] * plumage).coerceIn(0.0, 1.0)
                for (k in 0..2) t.p[3 * i + k] = (base[k] * (1 - v * (1 - tintP[k]))).toFloat()
            }
        }
        // lumière commune et très légère texture de verre (multiplicatives)
        val rnd = Random(7); val bruit = FloatArray(l * h) { rnd.nextGaussian().toFloat() }
        val nf = FairePartOutils.flouGaussien(bruit, l, h, 1.6 * S)
        val moy = nf.average(); val et = sqrt(nf.sumOf { (it - moy) * (it - moy) } / nf.size) + 1e-6
        for (i in 0 until l * h) if (plein[i]) {
            val px = (i % l) / S; val py = (i / l) / S
            val proj = ((px - 260.0) * -lumX + (py - 210.0) * -lumY) / 260.0
            val f = ((1 - LUMIERE * lisse(proj, -1.0, 1.0)) * (1 - TEXTURE * (0.5 + 0.5 * tanh(nf[i] / et)))).toFloat()
            for (k in 0..2) t.p[3 * i + k] *= f
        }
        t.quantifier()
        // plombs de la colombe (rendu validé : #6E5755, 1,2 u, pour les séparations comme pour le contour extérieur).
        // traits = true : hiérarchie — séparations des plumes 0,75 u plus claires, contours des groupes (aile, queue,
        // corps) 1,0 u, silhouette 1,2 u.
        val plomb = FairePartOutils.rvb(PLOMB_COLOMBE); val ep = (1.2 * S).roundToInt()
        if (traits) {
            for (p in c.pieces) if (p.role != "eye") FairePartOutils.peindre(t, FairePartOutils.trait(p.contour, (0.75 * S).roundToInt(), S), FairePartOutils.rvb("#8C7671"))
            for (g in c.groupes) FairePartOutils.peindre(t, FairePartOutils.trait(g, (1.0 * S).roundToInt(), S), plomb)
        } else for (p in c.pieces) if (p.role != "eye") FairePartOutils.peindre(t, FairePartOutils.trait(p.contour, ep, S), plomb)
        FairePartOutils.peindre(t, FairePartOutils.trait(c.silhouette, ep, S), plomb)
        for (p in c.pieces) if (p.role == "eye") FairePartOutils.peindre(t, FairePartOutils.polygone(p.contour, S), FairePartOutils.rvb(BASE.getValue("eye")))
        return t
    }
    private fun abs2(v: Double) = if (v < 0) -v else v

    /** Couche RVBA de la colombe sur la carte (fenêtre seulement), à l'échelle 1, puis réduite à 0,64. */
    private class Couche(val x0: Int, val y0: Int, val l: Int, val h: Int, val rvba: FloatArray)   // 0..255, non prémultiplié

    private val couchesEnCache = mutableMapOf<Triple<Boolean, Double, String>, Couche>()

    private fun couche(traits: Boolean, plumage: Double = 1.0, grisaille: String = TEINTE_GRISAILLE): Couche {
        val cle = Triple(traits, plumage, grisaille)
        couchesEnCache[cle]?.let { return it }
        val c = lireColombe(); val v = vignette(c, traits, plumage, grisaille)
        val ox = (c.off[0] * S).roundToInt(); val oy = (c.off[1] * S).roundToInt()
        // fenêtre de travail sur la carte d'origine (624 × 873,6 u à S = 4) : vignette + rameau
        val fx0 = ox - 8; val fy0 = oy - 8; val fl = v.l + 16 + (80 * S).toInt(); val fh = v.h + 16
        val t = Toile(fl, fh, floatArrayOf(0f, 0f, 0f)); val cou = BooleanArray(fl * fh)
        // collage de la colombe sous le masque de sa silhouette (élargie d'un demi-plomb)
        val mk = FairePartOutils.masque(FairePartOutils.polygone(c.masqueCollage, S), 0, 0, v.l, v.h)
        for (y in 0 until v.h) for (x in 0 until v.l) if (mk[y * v.l + x]) {
            val i = (y + oy - fy0) * fl + x + ox - fx0; cou[i] = true
            for (k in 0..2) t.p[3 * i + k] = v.p[3 * (y * v.l + x) + k]
        }
        // rameau : feuilles (légère grisaille), tige effilée, contours ; puis le bec par-dessus
        val rx = (c.pointe[0] + c.off[0]) * S - fx0; val ry = (c.pointe[1] + c.off[1]) * S - fy0
        for (f in c.feuilles) {
            val forme = FairePartOutils.polygone(f.contour, S, rx, ry); val bb = forme.bounds2D
            val x0 = max(floor(bb.minX).toInt() - 3, 0); val y0 = max(floor(bb.minY).toInt() - 3, 0)
            val x1 = min(floor(bb.maxX).toInt() + 4, fl); val y1 = min(floor(bb.maxY).toInt() + 4, fh); val bl = x1 - x0; val bh = y1 - y0
            val m = FairePartOutils.masque(forme, x0, y0, bl, bh); val de = FairePartOutils.distance(m, bl, bh)
            val base = FairePartOutils.rvb(f.couleur); val la = hypot(f.a1x - f.a0x, f.a1y - f.a0y); val ux = (f.a1x - f.a0x) / la; val uy = (f.a1y - f.a0y) / la
            for (y in 0 until bh) for (x in 0 until bl) if (m[y * bl + x]) {
                val lx = (x + x0 - rx) / S; val ly = (y + y0 - ry) / S
                val tt = ((lx - f.a0x) * ux + (ly - f.a0y) * uy) / la
                val s = 0.10 * (1 - tt.coerceIn(0.0, 1.0)) + 0.08 * exp(-(de[y * bl + x] / S) / 0.9)
                val i = (y + y0) * fl + x + x0; cou[i] = true
                for (k in 0..2) t.p[3 * i + k] = floor(((base[k] * (1 - 0.5 * s)).coerceIn(0.0, 1.0) * 255)).toFloat() / 255f
            }
        }
        val plomb = FairePartOutils.rvb(PLOMB_COLOMBE)
        FairePartOutils.peindre(t, FairePartOutils.polygone(c.tige, S, rx, ry), plomb, cou)
        for (b in c.bouts) FairePartOutils.peindre(t, Ellipse2D.Double(rx + (b[0] - b[2]) * S, ry + (b[1] - b[2]) * S, 2 * b[2] * S, 2 * b[2] * S), plomb, cou)
        for (f in c.feuilles) FairePartOutils.peindre(t, FairePartOutils.trait(f.contour, (1.2 * S).roundToInt(), S, rx, ry), plomb, cou)
        val bx = c.off[0] * S - fx0; val by = c.off[1] * S - fy0
        FairePartOutils.peindre(t, FairePartOutils.polygone(c.bec, S, bx, by), FairePartOutils.rvb("#E9B39F"), cou)
        FairePartOutils.peindre(t, FairePartOutils.trait(c.bec, (1.2 * S).roundToInt(), S, bx, by), plomb, cou)
        // réduction à 0,64 (comme echelle.py : couche de la carte entière 2496 × 3494 → 1597 × 2236, Lanczos, alpha prémultiplié)
        val L = (CARTE * S).toInt(); val H = (873.6 * S).toInt()
        val lo = (L * ECHELLE_COLOMBE).roundToInt(); val ho = (H * ECHELLE_COLOMBE).roundToInt()
        val src = FloatArray(fl * fh * 4) { k -> val i = k / 4; if (!cou[i]) 0f else if (k % 4 == 3) 255f else (t.p[3 * i + k % 4] * 255f).roundToInt().toFloat() }
        val ox0 = max(floor(fx0 * ECHELLE_COLOMBE).toInt() - 4, 0); val oy0 = max(floor(fy0 * ECHELLE_COLOMBE).toInt() - 4, 0)
        val ox1 = min(floor((fx0 + fl) * ECHELLE_COLOMBE).toInt() + 5, lo); val oy1 = min(floor((fy0 + fh) * ECHELLE_COLOMBE).toInt() + 5, ho)
        val r = FairePartOutils.reechantillonner(src, 4, fx0, fy0, fl, fh, L, H, lo, ho, FairePartOutils.LANCZOS, ox0, oy0, ox1 - ox0, oy1 - oy0)
        for (i in 0 until r.size / 4) {          // RGBa → RGBA
            val a = r[4 * i + 3]
            for (k in 0..2) r[4 * i + k] = if (a <= 0f) 0f else (r[4 * i + k] * 255f / a).roundToInt().coerceIn(0, 255).toFloat()
        }
        return Couche(ox0 + (TX * S).roundToInt(), oy0 + (TY * S).roundToInt(), ox1 - ox0, oy1 - oy0, r).also { couchesEnCache[cle] = it }
    }

    /**
     * Emprise de la colombe et du rameau posés sur la carte, en u : [xmin, ymin, xmax, ymax, cx, cy] (cx, cy = centre de
     * gravité de la silhouette). Sert aux compositions où le fond s'organise autour de la colombe.
     */
    fun emprise(traits: Boolean = true, plumage: Double = 1.45, grisaille: String = "#DCCBC9"): DoubleArray {
        val c = couche(traits, plumage, grisaille)
        var x0 = 1e9; var y0 = 1e9; var x1 = -1e9; var y1 = -1e9; var sx = 0.0; var sy = 0.0; var sa = 0.0
        for (y in 0 until c.h) for (x in 0 until c.l) {
            val a = c.rvba[4 * (y * c.l + x) + 3] / 255.0; if (a < 0.5) continue
            val X = (x + c.x0) / S; val Y = (y + c.y0) / S
            x0 = min(x0, X); y0 = min(y0, Y); x1 = max(x1, X); y1 = max(y1, Y); sx += X * a; sy += Y * a; sa += a
        }
        return doubleArrayOf(x0, y0, x1, y1, sx / sa, sy / sa)
    }

    fun poserColombe(t: Toile, dx: Int, dy: Int, traits: Boolean = false, plumage: Double = 1.0, ombre: Double = 0.0,
                     grisaille: String = TEINTE_GRISAILLE, flou: Double = 2.0) {
        val c = couche(traits, plumage, grisaille)
        if (ombre > 0) {
            // ombre portée très fine : silhouette décalée de (1,2 ; 1,8) u vers le bas à droite, adoucie (σ = 2 u)
            val m = (3.5 * flou * S).roundToInt() + 12; val ml = c.l + 2 * m; val mh = c.h + 2 * m; val ox = (1.2 * S).roundToInt(); val oy = (1.8 * S).roundToInt()
            val a = FloatArray(ml * mh)
            for (y in 0 until c.h) for (x in 0 until c.l) { val xx = x + m + ox; val yy = y + m + oy; if (xx < ml && yy < mh) a[yy * ml + xx] = c.rvba[4 * (y * c.l + x) + 3] / 255f }
            val fl = FairePartOutils.flouGaussien(a, ml, mh, flou * S)
            for (y in 0 until mh) for (x in 0 until ml) {
                val v = fl[y * ml + x]; if (v < 0.003f) continue
                val X = x - m + c.x0 + dx; val Y = y - m + c.y0 + dy; if (X !in 0 until t.l || Y !in 0 until t.h) continue
                ajusterOklab(t.p, Y * t.l + X, -ombre * v, 1.0)
            }
        }
        for (y in 0 until c.h) for (x in 0 until c.l) {
            val a = c.rvba[4 * (y * c.l + x) + 3] / 255f; if (a <= 0f) continue
            val X = x + c.x0 + dx; val Y = y + c.y0 + dy; if (X !in 0 until t.l || Y !in 0 until t.h) continue
            val i = Y * t.l + X
            for (k in 0..2) {
                val v = (c.rvba[4 * (y * c.l + x) + k] * a + t.p[3 * i + k] * 255f * (1 - a)).roundToInt().coerceIn(0, 255)
                t.p[3 * i + k] = v / 255f
            }
        }
    }

    /** Pièces superposées : chaque niveau projette une ombre fine (décalée vers le bas à droite) sur les niveaux inférieurs. */
    private fun ombresPortees(t: Toile, r: Reseau, force: Double) {
        val niv = NIVEAUX.getValue(r.nom); val l = t.l; val h = t.h
        val niveau = IntArray(l * h) { val id = idsPieces[it]; if (id < 0) -1 else niv[id] ?: 0 }
        val ox = (1.0 * S).roundToInt(); val oy = (1.4 * S).roundToInt(); val total = FloatArray(l * h)
        for (lv in 1..(niv.values.maxOrNull() ?: 0)) {
            val a = FloatArray(l * h)
            for (y in 0 until h) for (x in 0 until l) if (niveau[y * l + x] >= lv) { val xx = x + ox; val yy = y + oy; if (xx < l && yy < h) a[yy * l + xx] = 1f }
            val fl = FairePartOutils.flouGaussien(a, l, h, 1.6 * S)
            for (i in 0 until l * h) if (niveau[i] in 0 until lv) total[i] += fl[i]
        }
        for (i in 0 until l * h) if (total[i] > 0.003f) ajusterOklab(t.p, i, -force * minOf(total[i], 1.5f), 1.0)
    }

    // ================================================================== carte
    class Carte(val impression: Toile, val apercu: Toile)

    /** Rend une recette : fichier d'impression (149 mm, fond perdu) et aperçu (141 mm, format fini, angles droits). */
    fun rendre(recette: FairePartRecettes.Recette, matiere: Verre = Verre.DOUX): Carte = rendre(recette, Finition(verre = matiere))

    fun rendre(recette: FairePartRecettes.Recette, fin: Finition): Carte {
        val (t, b, l) = toile(recette, fin)
        return Carte(FairePartOutils.reduire(t, PX_IMPRESSION, PX_IMPRESSION), rogner(t, b, l))
    }

    /** Aperçu seul (format fini 141 mm, sans fond perdu) : pour les essais. */
    fun apercu(recette: FairePartRecettes.Recette, fin: Finition): Toile { val (t, b, l) = toile(recette, fin); return rogner(t, b, l) }

    /**
     * Toile de travail (4 px par u, format fini, sans fond perdu) d'une carte, avec verre et plombs mais SANS la colombe.
     * Sert à reprendre à l'identique le médaillon des finalistes dans d'autres compositions (FairePartCercleColombe).
     */
    fun travailSansColombe(recette: FairePartRecettes.Recette, fin: Finition): Toile {
        val r = reseau(recette.architecture)
        val v = verre(r, recette, fin)
        if (fin.ombres > 0) ombresPortees(v, r, fin.ombres)
        val b = (FOND_PERDU * S).roundToInt()
        val t = fondPerdu(v, b)
        plombs(t, r, recette, FOND_PERDU, fin)
        val l = v.l; val o = Toile(l, l)
        for (y in 0 until l) for (x in 0 until l) for (k in 0..2) o.p[3 * (y * l + x) + k] = t.p[3 * ((y + b) * t.l + x + b) + k]
        return o
    }

    private fun rogner(t: Toile, b: Int, l: Int): Toile {
        val rogne = Toile(l, l)
        for (y in 0 until l) for (x in 0 until l) for (k in 0..2) rogne.p[3 * (y * l + x) + k] = t.p[3 * ((y + b) * t.l + x + b) + k]
        return FairePartOutils.reduire(rogne, PX_APERCU, PX_APERCU)
    }

    private fun toile(recette: FairePartRecettes.Recette, fin: Finition): Triple<Toile, Int, Int> {
        val r = reseau(recette.architecture)
        val v = verre(r, recette, fin)
        if (fin.ombres > 0) ombresPortees(v, r, fin.ombres)
        val b = (FOND_PERDU * S).roundToInt()
        val t = fondPerdu(v, b)
        plombs(t, r, recette, FOND_PERDU, fin)
        poserColombe(t, b, b, fin.traitsColombe, fin.plumage, fin.ombreColombe, fin.grisailleColombe ?: TEINTE_GRISAILLE, fin.flouOmbreColombe)
        if (fin.papier > 0) for (y in 0 until t.h) for (x in 0 until t.l) {
            // grain de papier d'art : bruit très fin (≈ 0,15 et 0,5 mm), en clarté seulement
            val px = (x - b) / S; val py = (y - b) / S
            val e = fin.echellePapier
            val n = 0.6 * bruitValeur((px / e).toFloat(), (py / e).toFloat(), 127.1f, 311.7f) + 0.4 * bruitValeur((px / (3 * e) + 7).toFloat(), (py / (3 * e)).toFloat(), 269.5f, 183.3f) - 0.5
            ajusterOklab(t.p, y * t.l + x, fin.papier * 2 * n, 1.0)
        }
        return Triple(t, b, v.l)
    }
}