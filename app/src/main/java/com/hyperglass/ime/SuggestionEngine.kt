package com.hyperglass.ime

import android.content.Context

class SuggestionEngine(context: Context) {

    private val prefs = context.glassPrefs()
    private val learned = prefs.getStringSet(PrefKeys.LEARNED, emptySet())?.toMutableSet() ?: mutableSetOf()

    private val portuguese = listOf(
        "a", "de", "e", "em", "que", "o", "da", "um", "para", "com", "não", "uma", "os", "no", "se",
        "na", "por", "mais", "as", "dos", "como", "mas", "ao", "ele", "das", "à", "seu", "sua", "ou",
        "quando", "muito", "nos", "já", "eu", "também", "só", "pelo", "pela", "até", "isso", "ela",
        "entre", "depois", "sem", "mesmo", "aos", "seus", "quem", "nas", "me", "esse", "eles", "você",
        "essa", "num", "nem", "suas", "meu", "às", "minha", "numa", "pelos", "elas", "qual", "nós",
        "lhe", "deles", "essas", "esses", "pelas", "este", "dele", "tu", "te", "vocês", "vos", "lhes",
        "meus", "minhas", "teu", "tua", "teus", "tuas", "nosso", "nossa", "nossos", "nossas", "casa",
        "tempo", "pessoa", "mundo", "vida", "trabalho", "computador", "celular", "teclado", "amor",
        "amigo", "obrigado", "obrigada", "bom", "boa", "ruim", "melhor", "pior", "grande", "pequeno",
        "hoje", "amanhã", "ontem", "agora", "sempre", "nunca", "talvez", "sim", "não", "ok", "olá",
        "tudo", "nada", "algo", "alguém", "porque", "pois", "então", "assim", "aqui", "ali", "perto",
        "longe", "dia", "noite", "manhã", "tarde", "ano", "mês", "semana", "hora", "minuto", "segundo",
        "água", "comida", "café", "leite", "pão", "livro", "escola", "cidade", "país", "estado", "rua",
        "numero", "número", "senha", "email", "telefone", "endereço", "nome", "sobrenome", "idade"
    )

    private val english = listOf(
        "the", "be", "to", "of", "and", "a", "in", "that", "have", "i", "it", "for", "not", "on", "with",
        "he", "as", "you", "do", "at", "this", "but", "his", "by", "from", "they", "we", "say", "her", "she",
        "or", "an", "will", "my", "one", "all", "would", "there", "their", "what", "so", "up", "out", "if",
        "about", "who", "get", "which", "go", "me", "when", "make", "can", "like", "time", "no", "just",
        "him", "know", "take", "people", "into", "year", "your", "good", "some", "could", "them", "see",
        "other", "than", "then", "now", "look", "only", "come", "its", "over", "think", "also", "back",
        "after", "use", "two", "how", "our", "work", "first", "well", "way", "even", "new", "want",
        "because", "any", "these", "give", "day", "most", "us", "is", "hello", "thanks", "yes", "ok",
        "keyboard", "phone", "computer", "word", "world", "life", "love", "friend", "home", "water",
        "food", "coffee", "book", "school", "city", "country", "street", "number", "password", "email",
        "name", "age", "today", "tomorrow", "yesterday", "always", "never", "maybe", "here", "there"
    )

    fun suggest(word: String): List<String> {
        if (!prefs.getBoolean(PrefKeys.SUGGESTIONS, true)) return emptyList()
        if (word.length < 2) return emptyList()

        val language = prefs.getString(PrefKeys.LANGUAGE, "pt") ?: "pt"
        val base = if (language == "en") english else portuguese
        val query = word.lowercase()

        return (learned + base)
            .filter { it.startsWith(query) && it != query }
            .distinct()
            .sortedBy { candidate ->
                if (candidate in learned) -1 else {
                    val index = base.indexOf(candidate)
                    if (index >= 0) index else 5000
                }
            }
            .take(3)
    }

    fun learn(word: String) {
        if (word.length < 3) return
        learned.add(word.lowercase())
        prefs.edit().putStringSet(PrefKeys.LEARNED, learned).apply()
    }
}
