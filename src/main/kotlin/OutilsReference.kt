// OUTILS DE RÉFÉRENCE – MUG COLOMBE – ATELIER AVELIS
// Sans dépendance (ni OpenRNDR, ni bibliothèque JSON). Compilé et testé avec Kotlin 2.2.10.
import java.io.File
import kotlin.math.*

/** Reproduit exactement random.Random(seed) de Python 3 (Mersenne Twister MT19937). Une instance par piste. */
class PyRandom(seed: Long) {
    private val mt = IntArray(624)
    private var idx = 624
    private var gaussNext: Double? = null

    init {
        require(seed >= 0)
        val key = if (seed ushr 32 == 0L) intArrayOf(seed.toInt()) else intArrayOf(seed.toInt(), (seed ushr 32).toInt())
        initGenrand(19650218)
        var i = 1; var j = 0
        repeat(maxOf(624, key.size)) {
            mt[i] = (mt[i] xor ((mt[i - 1] xor (mt[i - 1] ushr 30)) * 1664525)) + key[j] + j
            i++; j++
            if (i >= 624) { mt[0] = mt[623]; i = 1 }
            if (j >= key.size) j = 0
        }
        repeat(623) {
            mt[i] = (mt[i] xor ((mt[i - 1] xor (mt[i - 1] ushr 30)) * 1566083941)) - i
            i++
            if (i >= 624) { mt[0] = mt[623]; i = 1 }
        }
        mt[0] = 0x80000000.toInt()
    }

    private fun initGenrand(s: Int) {
        mt[0] = s
        for (i in 1 until 624) mt[i] = 1812433253 * (mt[i - 1] xor (mt[i - 1] ushr 30)) + i
    }

    private fun next32(): Int {
        if (idx >= 624) {
            for (k in 0 until 624) {
                val y = (mt[k] and 0x80000000.toInt()) or (mt[(k + 1) % 624] and 0x7fffffff)
                mt[k] = mt[(k + 397) % 624] xor (y ushr 1) xor (if (y and 1 != 0) 0x9908b0df.toInt() else 0)
            }
            idx = 0
        }
        var y = mt[idx++]
        y = y xor (y ushr 11)
        y = y xor ((y shl 7) and 0x9d2c5680.toInt())
        y = y xor ((y shl 15) and 0xefc60000.toInt())
        return y xor (y ushr 18)
    }

    /** R.random() */
    fun random(): Double {
        val a = (next32() ushr 5).toLong(); val b = (next32() ushr 6).toLong()
        return (a * 67108864.0 + b) / 9007199254740992.0
    }
    /** R.uniform(a, b) */
    fun uniform(a: Double, b: Double) = a + (b - a) * random()
    private fun below(n: Int): Int {
        val k = 32 - n.countLeadingZeroBits()
        var r = next32() ushr (32 - k)
        while (r >= n) r = next32() ushr (32 - k)
        return r
    }
    /** R.choice(liste) */
    fun <T> choice(l: List<T>): T = l[below(l.size)]
    /** R.randint(a, b), bornes comprises */
    fun randint(a: Int, b: Int) = a + below(b - a + 1)
    /** R.shuffle(liste) */
    fun <T> shuffle(l: MutableList<T>) {
        for (i in l.size - 1 downTo 1) { val j = below(i + 1); val t = l[i]; l[i] = l[j]; l[j] = t }
    }
    /** R.gauss(mu, sigma) */
    fun gauss(mu: Double, sigma: Double): Double {
        val z = gaussNext ?: run {
            val a = random() * 2.0 * PI; val g = sqrt(-2.0 * ln(1.0 - random()))
            gaussNext = sin(a) * g
            return mu + cos(a) * g * sigma
        }
        gaussNext = null
        return mu + z * sigma
    }
}

/** Équivalent de ns(seed, sc, oc, g) : bruit 0..1, lu en coordonnées du repère 2700 x 1050. */
class NoiseField(private val octaves: List<Octave>, private val g: Double, private val min: Double, private val max: Double) {
    class Octave(val s: Double, val gw: Int, val gh: Int, val v: FloatArray)

    fun at(x: Double, y: Double): Double {
        var o = 0.0; var a = 1.0; var t = 0.0
        for (oc in octaves) { o += a * sample(oc, x, y); t += a; a *= g }
        return (o / t - min) / (max - min)
    }

    private fun sample(o: Octave, x: Double, y: Double): Double {
        val off = floor(o.s * 2.0)
        val sx = (off + x * 2.0 + 0.5) * o.gw / floor(o.gw * o.s * 2.0) - 0.5
        val sy = (off + y * 2.0 + 0.5) * o.gh / floor(o.gh * o.s * 2.0) - 0.5
        val ix = floor(sx).toInt(); val iy = floor(sy).toInt()
        val wx = weights(sx - ix); val wy = weights(sy - iy)
        var r = 0.0
        for (j in 0..3) for (i in 0..3)
            r += wx[i] * wy[j] * o.v[(iy + j - 1).coerceIn(0, o.gh - 1) * o.gw + (ix + i - 1).coerceIn(0, o.gw - 1)]
        return r
    }

    /** Bicubique avec A = -0,75 (même noyau que l'esquisse). */
    private fun weights(t: Double): DoubleArray {
        val a = -0.75; val u = t + 1; val m = 1 - t
        val w0 = ((a * u - 5 * a) * u + 8 * a) * u - 4 * a
        val w1 = ((a + 2) * t - (a + 3)) * t * t + 1
        val w2 = ((a + 2) * m - (a + 3)) * m * m + 1
        return doubleArrayOf(w0, w1, w2, 1 - w0 - w1 - w2)
    }

    companion object {
        /** Lit bruits.txt. Clé : "seed;sc", par exemple "3;900". */
        fun load(f: File): Map<String, NoiseField> {
            val out = LinkedHashMap<String, NoiseField>()
            val l = f.readLines().filter { it.isNotBlank() && !it.startsWith("#") }
            var i = 0
            while (i < l.size) {
                val h = l[i++].split(" ")            // CHAMP seed sc octaves g min max
                val oct = List(h[3].toInt()) {
                    val q = l[i++].split(" ")        // GRILLE s gw gh
                    val gw = q[2].toInt(); val gh = q[3].toInt(); val v = FloatArray(gw * gh)
                    for (r in 0 until gh) l[i++].trim().split(" ").forEachIndexed { c, z -> v[r * gw + c] = (z.toDouble() / 1e7).toFloat() }
                    Octave(q[1].toDouble(), gw, gh, v)
                }
                out["${h[1]};${h[2]}"] = NoiseField(oct, h[4].toDouble(), h[5].toDouble(), h[6].toDouble())
            }
            return out
        }
    }
}

fun smoothstep(a: Double, b: Double, x: Double): Double { val t = ((x - a) / (b - a)).coerceIn(0.0, 1.0); return t * t * (3 - 2 * t) }

/** hsh(a, b, k) de l'esquisse : pseudo-hasard par cellule (piste A et piste B). */
fun hsh(a: Double, b: Double, k: Double = 0.0): Double = abs(sin(a * 12.9898 + b * 78.233 + k * 37.719) * 43758.5453) % 1.0
