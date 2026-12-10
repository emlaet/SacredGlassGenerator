import org.openrndr.math.Vector2

// --------------------------------------------------
// GÉOMÉTRIE — utilitaires génériques sur les polygones
// --------------------------------------------------
//
// Extraits de Voronoi.kt le 10 déc. 2026, sans modification, quand les
// systèmes de composition du début (grille, sites, Voronoï, radial,
// Sunburst) ont été retirés : ce sont les seuls outils de ce fichier
// encore utilisés (par les croix, l'ange, les rosaces, le champ de rayons,
// la palette et le rendu).

fun findIntersection(
    start: Vector2,
    end: Vector2,
    midpoint: Vector2,
    dx: Double,
    dy: Double
): Vector2 {

    val startSide =
        (start.x - midpoint.x) * dx +
                (start.y - midpoint.y) * dy

    val endSide =
        (end.x - midpoint.x) * dx +
                (end.y - midpoint.y) * dy

    val t = startSide / (startSide - endSide)

    return Vector2(
        start.x + t * (end.x - start.x),
        start.y + t * (end.y - start.y)
    )
}

fun clipPolygon(
    polygon: List<Vector2>,
    midpoint: Vector2,
    dx: Double,
    dy: Double
): List<Vector2> {

    val result = mutableListOf<Vector2>()

    for (i in polygon.indices) {

        val current = polygon[i]

        val next = polygon[
            (i + 1) % polygon.size
        ]

        val currentSide =
            (current.x - midpoint.x) * dx +
                    (current.y - midpoint.y) * dy

        val nextSide =
            (next.x - midpoint.x) * dx +
                    (next.y - midpoint.y) * dy

        val currentInside = currentSide <= 0.0
        val nextInside = nextSide <= 0.0

        if (currentInside && nextInside) {

            result.add(next)

        } else if (currentInside && !nextInside) {

            val intersection = findIntersection(
                current,
                next,
                midpoint,
                dx,
                dy
            )

            result.add(intersection)

        } else if (!currentInside && nextInside) {

            val intersection = findIntersection(
                current,
                next,
                midpoint,
                dx,
                dy
            )

            result.add(intersection)
            result.add(next)
        }
    }

    return result
}

fun polygonCentroid(
    polygon: List<Vector2>
): Vector2 {

    var area = 0.0
    var centroidX = 0.0
    var centroidY = 0.0

    for (i in polygon.indices) {

        val current = polygon[i]

        val next = polygon[
            (i + 1) % polygon.size
        ]

        val cross =
            current.x * next.y -
                    next.x * current.y

        area += cross

        centroidX +=
            (current.x + next.x) * cross

        centroidY +=
            (current.y + next.y) * cross
    }

    area *= 0.5

    if (area == 0.0) {
        return polygon[0]
    }

    centroidX /= (6.0 * area)
    centroidY /= (6.0 * area)

    return Vector2(
        centroidX,
        centroidY
    )
}