package com.jarvis.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OfflineKnowledgeTest {
    @Test fun answersCommonGeography() {
        assertEquals("پایتخت ایران تهران است.", OfflineKnowledge.answer("پایتخت ایران چیه"))
        assertEquals("پایتخت فرانسه پاریس است.", OfflineKnowledge.answer("پایتخت فرانسه چیست؟"))
    }

    @Test fun answersScience() {
        assertEquals("منظومه شمسی هشت سیاره دارد.", OfflineKnowledge.answer("چند سیاره در منظومه شمسی"))
    }

    @Test fun calculatesPersianDigits() {
        assertEquals("جواب 20 است.", OfflineKnowledge.answer("۱۰ + ۱۰ چند میشه؟"))
    }

    @Test fun avoidsGuessingUnknownQuestions() {
        assertNull(OfflineKnowledge.answer("بهترین رستوران نزدیک من کجاست؟"))
    }
}
