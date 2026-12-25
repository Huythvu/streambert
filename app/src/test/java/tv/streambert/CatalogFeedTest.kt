package tv.streambert

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class CatalogFeedTest {
    @Test fun startupDoesNotRetryRejectedTokens() {
        var calls = 0
        assertThrows(DiscoveryError::class.java) {
            runBlocking { loadShelf(Shelf.WEEK) { calls++; throw DiscoveryError("Rejected") } }
        }
        assertEquals(1,calls)
    }

    @Test fun emptySearchUsesTrendingOfSelectedType() {
        for (kind in SearchKind.entries) {
            val type = if (kind == SearchKind.ALL) "all" else kind.endpoint
            val api = Tmdb("test") { path,_ ->
                assertEquals("trending/$type/week?language=en-US&page=1",path)
                """{"results":[]}"""
            }
            assertTrue(api.browse(Listing(Shelf.SEARCH,kind=kind),1).items.isEmpty())
        }
    }

    @Test fun multiSearchKeepsIdenticalIdsAcrossTypesAndEscapesQueries() {
        val api = Tmdb("test") { path,_ ->
            assertEquals("search/multi?language=en-US&include_adult=false&query=A+%26+B&page=2",path)
            """{"total_pages":3,"results":[{"media_type":"person","id":9,"name":"A","profile_path":"/a.jpg"},
                {"media_type":"tv","id":9,"name":"B"},{"media_type":"movie","id":9,"title":"C"},
                {"media_type":"person","id":10,"name":"Hidden","adult":true},{"media_type":"movie","id":9,"title":"C"}]}"""
        }
        val page = api.browse(Listing(Shelf.SEARCH,query=" A & B "),2)
        assertTrue(page.more)
        assertEquals(listOf("person.9","tv.9","9"),page.items.map { it.key })
    }

    @Test fun typeFiltersAndLastPage() {
        val api = Tmdb("test") { path,_ ->
            assertTrue(path.startsWith("search/tv?"))
            """{"total_pages":1,"results":[{"id":7,"name":"S"}]}"""
        }
        val result = api.browse(Listing(Shelf.SEARCH,query="S",kind=SearchKind.SHOWS),1)
        assertEquals("tv.7",result.items.single().key)
        assertFalse(result.more)
        assertThrows(IllegalArgumentException::class.java) { api.browse(Listing(Shelf.WEEK),501) }
    }

    @Test fun retryPreservesPageAndRemovesDuplicates() = runBlocking {
        val feed = CatalogFeed()
        fun title(id:Int) = CatalogItem.Title(Film(id,"Film","","",null,null,0.0))
        feed.load { CatalogPage(listOf(title(1)),true) }
        feed.load { throw java.io.IOException() }
        assertEquals(2,feed.next)
        assertTrue(feed.error.isNotEmpty())
        feed.load { page -> assertEquals(2,page); CatalogPage(listOf(title(1),title(2)),false) }
        assertEquals(listOf("1","2"),feed.items.map { it.key })
        assertEquals("",feed.error)
        feed.load { fail("Already at last page"); error("unreachable") }
    }

    @Test fun navigationPreservesSearchAndFilters() {
        val nav = CatalogNav()
        nav.navigate(Destination.SEARCH)
        nav.type("a".repeat(150))
        nav.kind = SearchKind.PEOPLE
        nav.navigate(Destination.DISCOVER)
        nav.filters = Filters(tv=true,year=2020)
        nav.navigate(Destination.SEARCH)
        assertEquals(128,nav.query.length)
        assertEquals(SearchKind.PEOPLE,nav.kind)
        assertEquals(2020,nav.filters.year)
    }
}
