package it.esempio.lungolastrada

/** Categorie riconosciute dalle parole nel titolo e nella descrizione della voce di Wikipedia. */
enum class Category(val label: String, val words: List<String>) {
    RELIGIONE(
        "Chiese e luoghi sacri",
        listOf("chiesa", "basilica", "cattedrale", "duomo", "santuario", "abbazia", "convento",
            "monastero", "pieve", "cappella", "battistero", "eremo", "sinagoga", "moschea",
            "church", "cathedral", "abbey", "monastery", "chapel")
    ),
    CASTELLI(
        "Castelli e fortezze",
        listOf("castello", "rocca", "fortezza", "torre", "mura ", "cinta muraria", "forte ",
            "bastione", "castle", "fortress", "tower")
    ),
    MUSEI(
        "Musei e gallerie",
        listOf("museo", "galleria d'arte", "pinacoteca", "museum", "gallery")
    ),
    NATURA(
        "Natura e panorami",
        listOf("parco", "lago", "monte ", "montagna", "cascata", "riserva", "giardino", "fiume",
            "grotta", "valle", "spiaggia", "belvedere", "oasi", "bosco",
            "park", "lake", "mountain", "waterfall", "garden", "beach", "cave")
    ),
    STORIA(
        "Monumenti e storia",
        listOf("monumento", "palazzo", "villa", "teatro", "anfiteatro", "ponte", "piazza",
            "fontana", "archeologic", "rovine", "acquedotto", "necropoli", "terme", "borgo",
            "memoriale", "palace", "bridge", "theatre", "theater", "ruins", "monument", "square")
    ),
    ALTRO("Altro", emptyList());

    companion object {
        fun of(title: String, description: String): Category {
            val t = "$title $description ".lowercase()
            return entries.firstOrNull { c -> c.words.any { t.contains(it) } } ?: ALTRO
        }
    }
}
