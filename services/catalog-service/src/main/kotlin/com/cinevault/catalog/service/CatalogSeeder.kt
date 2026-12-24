package com.cinevault.catalog.service

import com.cinevault.catalog.domain.CreditRole
import com.cinevault.catalog.domain.PersonDiscipline
import com.cinevault.catalog.repository.CatalogRepository
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.ApplicationArguments
import org.springframework.boot.ApplicationRunner
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.stereotype.Component
import org.springframework.transaction.support.TransactionTemplate
import java.awt.BasicStroke
import java.awt.Color
import java.awt.Font
import java.awt.GradientPaint
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.time.Instant
import java.util.UUID
import javax.imageio.ImageIO

@Component
class CatalogSeeder(
    private val repository: CatalogRepository,
    private val domainService: CatalogDomainService,
    private val transactionTemplate: TransactionTemplate,
    @Value("\${cinevault.seed.enabled:false}")
    private val seedEnabled: Boolean,
) : ApplicationRunner {
    private val log = LoggerFactory.getLogger(javaClass)

    override fun run(args: ApplicationArguments) {
        if (!seedEnabled) return
        seedPeople()
        val artworkSeeded = seedMovies()
        log.info(
            "Catalog seeder ensured {} people and {} films ({} S3 posters minted)",
            SEED_PEOPLE.size,
            SEED_MOVIES.size,
            artworkSeeded,
        )
    }

    private fun seedPeople() {
        val baseTime = Instant.parse("2025-01-15T12:00:00Z")
        SEED_PEOPLE.forEachIndexed { idx, seed ->
            try {
                transactionTemplate.executeWithoutResult {
                    if (!repository.existsPersonById(seed.id)) {
                        repository.insertPerson(
                            id = seed.id,
                            name = seed.name,
                            biography = seed.biography,
                            birthYear = seed.birthYear,
                            disciplines = seed.disciplines,
                            actor = "curator@cinevault.club",
                            now = baseTime.plusSeconds(idx * 3600L),
                        )
                    }
                }
            } catch (_: DataIntegrityViolationException) {
                log.debug("Seed person {} already inserted by peer replica", seed.id)
            }
        }
    }

    private fun seedMovies(): Int {
        val baseTime = Instant.parse("2025-02-01T18:00:00Z")
        var artworkSeeded = 0

        SEED_MOVIES.forEachIndexed { idx, seed ->
            try {
                transactionTemplate.executeWithoutResult {
                    if (!repository.existsMovieById(seed.id)) {
                        repository.insertMovie(
                            id = seed.id,
                            title = seed.title,
                            synopsis = seed.synopsis,
                            releaseYear = seed.releaseYear,
                            runtimeMinutes = seed.runtimeMinutes,
                            genres = seed.genres,
                            rating = seed.rating,
                            actor = "curator@cinevault.club",
                            now = baseTime.plusSeconds(idx * 7200L),
                        )
                        seed.credits.forEachIndexed { cIdx, c ->
                            repository.insertSeedCredit(
                                id = c.id,
                                movieId = seed.id,
                                personId = c.personId,
                                role = c.role,
                                characterName = c.characterName,
                                billingOrder = cIdx,
                            )
                        }
                    }
                }
            } catch (_: DataIntegrityViolationException) {
                log.debug("Seed movie {} already inserted by peer replica", seed.id)
            }

            val existing = repository.findMovieById(seed.id)
            if (existing != null && existing.artwork == null) {
                runCatching {
                    domainService.seedMovieArtwork(
                        movieId = seed.id,
                        rawBytes = renderStarterPosterPng(seed),
                        actor = "curator@cinevault.club",
                    )
                    artworkSeeded++
                }.onFailure { ex ->
                    log.warn("Deferred poster artwork seed for '{}': {}", seed.title, ex.message)
                }
            }
        }
        return artworkSeeded
    }

    private fun renderStarterPosterPng(spec: SeedMovie): ByteArray {
        val w = 640
        val h = 800
        val image = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
        val g = image.createGraphics()
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
            g.paint = GradientPaint(0f, 0f, spec.bgTop, 0f, h.toFloat(), spec.bgBottom)
            g.fillRect(0, 0, w, h)

            g.color = Color(239, 236, 228, 38)
            g.stroke = BasicStroke(2f)
            g.drawRect(24, 24, w - 48, h - 48)

            when (spec.motif % 6) {
                0 -> {
                    g.color = Color(spec.accent.red, spec.accent.green, spec.accent.blue, 190)
                    g.fillPolygon(intArrayOf(320, 120, 520), intArrayOf(140, 620, 620), 3)
                    g.color = Color(0x12, 0x11, 0x10)
                    g.fillRect(314, 110, 12, 520)
                    g.color = spec.accent
                    g.fillOval(294, 124, 52, 22)
                }
                1 -> {
                    g.color = Color(239, 236, 228, 175)
                    for (i in 0..9) {
                        g.fillRect(72, 140 + i * 44, w - 144, 16)
                    }
                    g.color = spec.accent
                    g.fillOval(210, 290, 220, 220)
                }
                2 -> {
                    g.color = spec.accent
                    g.fillOval(360, 160, 120, 120)
                    g.color = Color(239, 236, 228, 35)
                    g.fillRect(24, 440, w - 48, 336)
                    g.color = Color(spec.accent.red, spec.accent.green, spec.accent.blue, 170)
                    for (i in 0..5) {
                        val barW = 140 - i * 18
                        g.fillRect(420 - barW / 2, 470 + i * 26, barW, 5)
                    }
                }
                3 -> {
                    for (r in listOf(220, 170, 120, 72)) {
                        g.color = Color(spec.accent.red, spec.accent.green, spec.accent.blue, 55 + (240 - r) / 2)
                        g.stroke = BasicStroke(3f)
                        g.drawOval(w / 2 - r, 350 - r, r * 2, r * 2)
                    }
                    g.color = spec.accent
                    g.fillOval(w / 2 - 34, 316, 68, 68)
                }
                4 -> {
                    g.color = spec.accent
                    g.fillOval(160, 180, 320, 320)
                    g.color = spec.bgBottom
                    g.fillOval(240, 155, 250, 250)
                }
                else -> {
                    g.color = Color(spec.accent.red, spec.accent.green, spec.accent.blue, 210)
                    g.fillPolygon(intArrayOf(320, 130, 510), intArrayOf(150, 540, 540), 3)
                    g.color = spec.bgBottom
                    g.fillOval(250, 340, 140, 140)
                }
            }

            g.color = Color(0xEF, 0xEC, 0xE4)
            g.font = Font(Font.SERIF, Font.ITALIC, 44)
            g.drawString(spec.title, 48, 712)

            g.color = Color(239, 236, 228, 175)
            g.font = Font(Font.MONOSPACED, Font.PLAIN, 18)
            g.drawString(
                "${spec.releaseYear}  ·  ${spec.runtimeMinutes} MIN  ·  ${spec.genres.joinToString(" / ").uppercase()}",
                48,
                748,
            )
        } finally {
            g.dispose()
        }

        val out = ByteArrayOutputStream()
        ImageIO.write(image, "png", out)
        return out.toByteArray()
    }

    data class SeedPerson(
        val id: UUID,
        val name: String,
        val biography: String,
        val birthYear: Int,
        val disciplines: List<PersonDiscipline>,
    )

    data class SeedCredit(
        val id: UUID,
        val personId: UUID,
        val role: CreditRole,
        val characterName: String = "",
    )

    data class SeedMovie(
        val id: UUID,
        val title: String,
        val synopsis: String,
        val releaseYear: Int,
        val runtimeMinutes: Int,
        val genres: List<String>,
        val rating: Double,
        val credits: List<SeedCredit>,
        val bgTop: Color,
        val bgBottom: Color,
        val accent: Color,
        val motif: Int,
    )

    companion object {
        val CLARA_VANCE: UUID = UUID.fromString("10000000-0000-4000-8000-000000000001")
        val ELENA_MOREAU: UUID = UUID.fromString("10000000-0000-4000-8000-000000000002")
        val KENJI_SATO: UUID = UUID.fromString("10000000-0000-4000-8000-000000000003")
        val SOFIA_MENDES: UUID = UUID.fromString("10000000-0000-4000-8000-000000000004")
        val JULIAN_THORNE: UUID = UUID.fromString("10000000-0000-4000-8000-000000000005")
        val HANNAH_LIN: UUID = UUID.fromString("10000000-0000-4000-8000-000000000006")
        val THEO_LINDQVIST: UUID = UUID.fromString("10000000-0000-4000-8000-000000000007")
        val AMELIE_LAURENT: UUID = UUID.fromString("10000000-0000-4000-8000-000000000008")

        val STILLWATER: UUID = UUID.fromString("20000000-0000-4000-8000-000000000001")
        val CITRUS_DAYS: UUID = UUID.fromString("20000000-0000-4000-8000-000000000002")
        val NIGHT_BUS: UUID = UUID.fromString("20000000-0000-4000-8000-000000000003")
        val THE_MUSE: UUID = UUID.fromString("20000000-0000-4000-8000-000000000004")
        val NORTHBOUND: UUID = UUID.fromString("20000000-0000-4000-8000-000000000005")
        val RAIN_AGAIN: UUID = UUID.fromString("20000000-0000-4000-8000-000000000006")
        val THE_QUIET_COAST: UUID = UUID.fromString("20000000-0000-4000-8000-000000000007")
        val THE_LONG_WAY_HOME: UUID = UUID.fromString("20000000-0000-4000-8000-000000000008")
        val UP_HERE: UUID = UUID.fromString("20000000-0000-4000-8000-000000000009")

        private fun credit(
            id: String,
            personId: UUID,
            role: CreditRole,
            character: String = "",
        ) = SeedCredit(UUID.fromString(id), personId, role, character)

        val SEED_PEOPLE =
            listOf(
                SeedPerson(
                    id = CLARA_VANCE,
                    name = "Clara Vance",
                    biography =
                        "Director and screenwriter known for warm coastal dramas " +
                            "bathed in late-afternoon light.",
                    birthYear = 1982,
                    disciplines = listOf(PersonDiscipline.CREATOR),
                ),
                SeedPerson(
                    id = ELENA_MOREAU,
                    name = "Elena Moreau",
                    biography =
                        "French-Canadian filmmaker and actor crafting intimate stories " +
                            "about memory and home.",
                    birthYear = 1986,
                    disciplines = listOf(PersonDiscipline.CREATOR, PersonDiscipline.CAST),
                ),
                SeedPerson(
                    id = KENJI_SATO,
                    name = "Kenji Sato",
                    biography =
                        "Cinematographer and director celebrated for rain-lit urban " +
                            "nocturnal journeys and quiet trains.",
                    birthYear = 1979,
                    disciplines = listOf(PersonDiscipline.CREATOR),
                ),
                SeedPerson(
                    id = SOFIA_MENDES,
                    name = "Sofia Mendes",
                    biography =
                        "Lisbon-born lead actor bringing effortless warmth and quiet " +
                            "humor to contemporary indie cinema.",
                    birthYear = 1991,
                    disciplines = listOf(PersonDiscipline.CAST),
                ),
                SeedPerson(
                    id = JULIAN_THORNE,
                    name = "Julian Thorne",
                    biography =
                        "Character actor and stage veteran whose gentle baritone " +
                            "anchors Stillwater and Northbound.",
                    birthYear = 1974,
                    disciplines = listOf(PersonDiscipline.CAST),
                ),
                SeedPerson(
                    id = HANNAH_LIN,
                    name = "Hannah Lin",
                    biography =
                        "Acclaimed lead actor and producer championing small-town " +
                            "mysteries and heartfelt comedies.",
                    birthYear = 1989,
                    disciplines = listOf(PersonDiscipline.CAST, PersonDiscipline.CREATOR),
                ),
                SeedPerson(
                    id = THEO_LINDQVIST,
                    name = "Theo Lindqvist",
                    biography =
                        "Nordic writer-director whose visual grammar pairs pine-forest " +
                            "silence with glowing interiors.",
                    birthYear = 1984,
                    disciplines = listOf(PersonDiscipline.CREATOR),
                ),
                SeedPerson(
                    id = AMELIE_LAURENT,
                    name = "Amélie Laurent",
                    biography =
                        "Award-winning actor known for lyrical performances across " +
                            "European and North American features.",
                    birthYear = 1993,
                    disciplines = listOf(PersonDiscipline.CAST),
                ),
            )

        val SEED_MOVIES =
            listOf(
                SeedMovie(
                    id = CITRUS_DAYS,
                    title = "Citrus Days",
                    synopsis =
                        "Two estranged sisters reopen their grandmother's Amalfi orchard " +
                            "over one luminous Mediterranean summer.",
                    releaseYear = 2024,
                    runtimeMinutes = 104,
                    genres = listOf("Romance", "Drama"),
                    rating = 8.1,
                    credits =
                        listOf(
                            credit("30000000-0000-4000-8000-000000000011", CLARA_VANCE, CreditRole.DIRECTOR),
                            credit("30000000-0000-4000-8000-000000000012", SOFIA_MENDES, CreditRole.ACTOR, "Lucia"),
                            credit("30000000-0000-4000-8000-000000000013", AMELIE_LAURENT, CreditRole.ACTOR, "Chiara"),
                        ),
                    bgTop = Color(0x28, 0x20, 0x16),
                    bgBottom = Color(0x11, 0x0E, 0x0A),
                    accent = Color(0xE3, 0x9A, 0x4A),
                    motif = 4,
                ),
                SeedMovie(
                    id = NIGHT_BUS,
                    title = "Night Bus",
                    synopsis =
                        "On the final cross-town route through a rainy midnight city, " +
                            "five strangers trade stories that quietly reshape their morning.",
                    releaseYear = 2023,
                    runtimeMinutes = 98,
                    genres = listOf("Mystery", "Drama"),
                    rating = 7.9,
                    credits =
                        listOf(
                            credit("30000000-0000-4000-8000-000000000021", KENJI_SATO, CreditRole.DIRECTOR),
                            credit("30000000-0000-4000-8000-000000000022", HANNAH_LIN, CreditRole.ACTOR, "Mina"),
                        ),
                    bgTop = Color(0x1B, 0x18, 0x16),
                    bgBottom = Color(0x0E, 0x0C, 0x0A),
                    accent = Color(0xD9, 0x5D, 0x39),
                    motif = 1,
                ),
                SeedMovie(
                    id = THE_MUSE,
                    title = "The Muse",
                    synopsis =
                        "A portrait painter in Montreal discovers that the subject of her " +
                            "career-defining triptych has been quietly curating her own story.",
                    releaseYear = 2025,
                    runtimeMinutes = 118,
                    genres = listOf("Drama", "Indie"),
                    rating = 8.6,
                    credits =
                        listOf(
                            credit("30000000-0000-4000-8000-000000000031", ELENA_MOREAU, CreditRole.DIRECTOR),
                            credit("30000000-0000-4000-8000-000000000032", ELENA_MOREAU, CreditRole.WRITER),
                            credit("30000000-0000-4000-8000-000000000033", AMELIE_LAURENT, CreditRole.ACTOR, "Camille"),
                        ),
                    bgTop = Color(0x28, 0x22, 0x1E),
                    bgBottom = Color(0x13, 0x10, 0x0F),
                    accent = Color(0xE8, 0xDF, 0xCE),
                    motif = 3,
                ),
                SeedMovie(
                    id = NORTHBOUND,
                    title = "Northbound",
                    synopsis =
                        "A retired cartographer and his granddaughter hike an alpine pass " +
                            "before winter closes the cabin trail.",
                    releaseYear = 2024,
                    runtimeMinutes = 112,
                    genres = listOf("Adventure", "Drama"),
                    rating = 8.2,
                    credits =
                        listOf(
                            credit("30000000-0000-4000-8000-000000000041", THEO_LINDQVIST, CreditRole.DIRECTOR),
                            credit("30000000-0000-4000-8000-000000000042", JULIAN_THORNE, CreditRole.ACTOR, "Henrik"),
                            credit("30000000-0000-4000-8000-000000000043", SOFIA_MENDES, CreditRole.ACTOR, "Freja"),
                        ),
                    bgTop = Color(0x11, 0x2B, 0x26),
                    bgBottom = Color(0x0A, 0x16, 0x14),
                    accent = Color(0xE8, 0xDF, 0xCE),
                    motif = 5,
                ),
                SeedMovie(
                    id = RAIN_AGAIN,
                    title = "Rain, Again",
                    synopsis =
                        "Inside a secondhand bookshop during a week-long autumn storm, " +
                            "a letter tucked in a novel sparks an unexpected friendship.",
                    releaseYear = 2024,
                    runtimeMinutes = 94,
                    genres = listOf("Drama", "Romance"),
                    rating = 8.0,
                    credits =
                        listOf(
                            credit("30000000-0000-4000-8000-000000000051", KENJI_SATO, CreditRole.CINEMATOGRAPHER),
                            credit("30000000-0000-4000-8000-000000000052", HANNAH_LIN, CreditRole.ACTOR, "Nora"),
                        ),
                    bgTop = Color(0x1F, 0x18, 0x29),
                    bgBottom = Color(0x0E, 0x0C, 0x12),
                    accent = Color(0xE3, 0x9A, 0x4A),
                    motif = 0,
                ),
                SeedMovie(
                    id = THE_QUIET_COAST,
                    title = "The Quiet Coast",
                    synopsis =
                        "A lighthouse keeper writes weekly radio weather poems that " +
                            "gently unite a scattered maritime village.",
                    releaseYear = 2023,
                    runtimeMinutes = 109,
                    genres = listOf("Drama", "Indie"),
                    rating = 8.5,
                    credits =
                        listOf(
                            credit("30000000-0000-4000-8000-000000000061", CLARA_VANCE, CreditRole.DIRECTOR),
                            credit("30000000-0000-4000-8000-000000000062", JULIAN_THORNE, CreditRole.ACTOR, "Arthur"),
                        ),
                    bgTop = Color(0x17, 0x26, 0x27),
                    bgBottom = Color(0x0D, 0x14, 0x15),
                    accent = Color(0xE3, 0x9A, 0x4A),
                    motif = 2,
                ),
                SeedMovie(
                    id = THE_LONG_WAY_HOME,
                    title = "The Long Way Home",
                    synopsis =
                        "A vintage sleeper train crossing seven valleys becomes a rolling " +
                            "salon for musicians, bakers, and daydreamers.",
                    releaseYear = 2024,
                    runtimeMinutes = 106,
                    genres = listOf("Adventure", "Comedy"),
                    rating = 8.1,
                    credits =
                        listOf(
                            credit("30000000-0000-4000-8000-000000000071", KENJI_SATO, CreditRole.DIRECTOR),
                            credit("30000000-0000-4000-8000-000000000072", SOFIA_MENDES, CreditRole.ACTOR, "Inês"),
                        ),
                    bgTop = Color(0x21, 0x1C, 0x16),
                    bgBottom = Color(0x10, 0x0E, 0x0B),
                    accent = Color(0xD9, 0x5D, 0x39),
                    motif = 3,
                ),
                SeedMovie(
                    id = UP_HERE,
                    title = "Up Here",
                    synopsis = "A family of balloon makers prepares one final sunrise launch over an autumn valley.",
                    releaseYear = 2025,
                    runtimeMinutes = 96,
                    genres = listOf("Family", "Adventure"),
                    rating = 7.9,
                    credits =
                        listOf(
                            credit("30000000-0000-4000-8000-000000000081", ELENA_MOREAU, CreditRole.PRODUCER),
                            credit("30000000-0000-4000-8000-000000000082", HANNAH_LIN, CreditRole.ACTOR, "Mae"),
                        ),
                    bgTop = Color(0x2D, 0x18, 0x12),
                    bgBottom = Color(0x12, 0x0E, 0x0D),
                    accent = Color(0xE3, 0x9A, 0x4A),
                    motif = 4,
                ),
                SeedMovie(
                    id = STILLWATER,
                    title = "Stillwater",
                    synopsis =
                        "A sound recordist returns to her childhood lake and discovers " +
                            "a summer preserved on an old reel of tape.",
                    releaseYear = 2025,
                    runtimeMinutes = 114,
                    genres = listOf("Drama", "Indie"),
                    rating = 8.4,
                    credits =
                        listOf(
                            credit("30000000-0000-4000-8000-000000000001", THEO_LINDQVIST, CreditRole.DIRECTOR),
                            credit("30000000-0000-4000-8000-000000000002", CLARA_VANCE, CreditRole.WRITER),
                            credit("30000000-0000-4000-8000-000000000003", AMELIE_LAURENT, CreditRole.ACTOR, "Clara"),
                            credit("30000000-0000-4000-8000-000000000004", JULIAN_THORNE, CreditRole.ACTOR, "Thomas"),
                        ),
                    bgTop = Color(0x16, 0x24, 0x22),
                    bgBottom = Color(0x0B, 0x11, 0x10),
                    accent = Color(0xD9, 0x5D, 0x39),
                    motif = 2,
                ),
            )
    }
}
