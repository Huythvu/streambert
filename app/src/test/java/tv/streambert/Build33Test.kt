package tv.streambert

import kotlinx.coroutines.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class Build33Test {
    @Test fun shortcutsPreserveMediaTypeAndUseOnlyValidIds() {
        val data = TitleDetails.read(JSONObject("""{"genres":[{"id":18,"name":"Drama"},{"name":"Broken"}],
            "original_language":"ja","created_by":[{"id":4,"name":"Maker"}]}"""))
        val show = Film(5,"Show","2021","",null,null,0.0,true)
        val links = data.shortcuts(show).toMap()
        assertEquals(setOf("Drama","Japanese","2021"),links.keys)
        assertTrue(links.values.all { it.filters!!.tv })
        assertEquals(setOf(Genre(18,"Drama")),links.getValue("Drama").filters!!.genres)
        assertEquals("ja",links.getValue("Japanese").filters!!.language)
        assertEquals(2021,links.getValue("2021").filters!!.year)
        assertEquals(JobRole.CREATOR,data.links.single().role)
        assertTrue(TitleDetails.read(JSONObject()).shortcuts(show.copy(year="")).isEmpty())
    }

    @Test fun creditsKeepRolesSeparateAndReuseResults() {
        var requests = 0
        val api = Tmdb("test") { _,_ ->
            requests++
            """{"cast":[{"id":1,"title":"Cast"}],"crew":[{"id":2,"title":"Directed","job":"Director"},
                {"id":3,"title":"Other","job":"Writer"},{"id":4,"name":"Created","media_type":"tv","job":"Creator"}]}"""
        }
        val link = Credit(7,"Person")
        repeat(2) {
            assertEquals(1,api.works(link).single().id)
            assertEquals(2,api.works(link.copy(role=JobRole.DIRECTOR)).single().id)
            assertEquals(4,api.works(link.copy(role=JobRole.CREATOR)).single().id)
        }
        assertEquals(3,requests)
    }

    @Test fun movingPastTabsSkipsNetworkWork() = runBlocking {
        val calls = mutableListOf<Int>()
        fun fetch(n: Int): List<Episode> { calls.add(n); return listOf(Episode(n,1,"Pilot")) }
        val skipped = launch(start=CoroutineStart.UNDISPATCHED) { previewEpisodes(1,false,::fetch) }
        skipped.cancelAndJoin()
        assertEquals(2,previewEpisodes(2,true,::fetch).single().season)
        assertEquals(listOf(2),calls)
    }
}
