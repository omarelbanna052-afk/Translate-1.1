package com.screentranslator

/** رموز اللغات بتاعت ML Kit وأسماؤها */
val LANGUAGES = listOf(
    "en" to "الإنجليزية", "ar" to "العربية", "fr" to "الفرنسية", "es" to "الإسبانية",
    "de" to "الألمانية", "it" to "الإيطالية", "tr" to "التركية", "pt" to "البرتغالية",
    "nl" to "الهولندية", "id" to "الإندونيسية", "zh" to "الصينية", "ja" to "اليابانية",
    "ko" to "الكورية", "hi" to "الهندية", "ru" to "الروسية", "fa" to "الفارسية", "ur" to "الأوردو"
)

/** اللغات اللي البرنامج يقدر يقراها من الشاشة */
val SOURCES = LANGUAGES.filter { it.first !in listOf("ru", "fa", "ur") }
