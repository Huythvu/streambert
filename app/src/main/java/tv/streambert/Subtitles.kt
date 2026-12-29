package tv.streambert

import android.net.Uri
import android.content.ContentResolver
import java.util.Locale

internal data class CaptionTrack(val index: Int, val title: String, val active: Boolean, val language: String = "") {
    val preference get() = language.ifBlank { title }.lowercase(Locale.ROOT)
}

internal fun parseTracks(raw: String?): List<CaptionTrack> = runCatching {
    val items = org.json.JSONArray(raw ?: "[]")
    (0 until minOf(items.length(), 100)).mapNotNull { i ->
        val item = items.optJSONObject(i) ?: return@mapNotNull null
        val index = item.optInt("index", -1)
        if (index !in 0..999) return@mapNotNull null
        val language = Locale.forLanguageTag(item.optString("lang")).getDisplayName(Locale.ENGLISH)
        val label = item.optString("title").trim().ifBlank { language }.ifBlank { "Track " + (i+1) }
        val tag = item.optString("lang").take(32)
        // Vidfast labels its placeholder tracks "und", including English (full).
        val code = if (tag.equals("und", true))
            languageKey(label.substringBefore(" (")).takeIf { it in subtitleLanguages }.orEmpty()
        else tag
        CaptionTrack(index, label.take(70), item.optBoolean("active"), code)
    }
}.getOrDefault(emptyList())

// The only value sent back to the page is a numeric index. Keep file contents on the TV.
internal fun captionScript(choice: Int? = null): String {
    require(choice == null || choice in -1..999)
    return """
    (function(){
      const v=document.querySelector('video');
      if(!v) return [];
      const pick=$choice;
      // Some providers render their own tracks and expose only a placeholder on the video.
      try {
      if(typeof window.jwplayer==='function'){
        const p=window.jwplayer();
        if(p && p.getCaptionsList && p.setCurrentCaptions && p.getCurrentCaptions){
          const list=p.getCaptionsList();
          if(list.length>1){
            if(pick!==null && pick<list.length) p.setCurrentCaptions(pick<0?0:pick);
            return list.map((t,index)=>({index,title:t.label,lang:t.language,
              active:index===p.getCurrentCaptions()})).slice(1);
          }
        }
      }
      } catch (_) {}
      const player=v.closest('media-player,[data-media-player]');
      function captions(list){
        return Array.from(list||[]).map((t,index)=>({t,index}))
          .filter(x=>x.t.kind==='subtitles'||x.t.kind==='captions');
      }
      const native=captions(v.textTracks);
      // Vidfast uses empty native tracks to signal its own caption renderer.
      // Changing mode alone doesn't load cues. Use only a matching subtitle row.
      if(location.hostname==='vidfast.vc' && v.matches('.vf-video') && native.length){
        const error=document.querySelector('.vf-notice')?.textContent?.trim()||'';
        const rows=()=>native.map(({t,index})=>({index,title:t.label,lang:t.language,
          active:(t.mode==='showing'||t.mode==='hidden') && !error.startsWith(t.label+' could not be loaded')}));
        const button=document.querySelector('.vf-player .vf-subtitles-button');
        const chosen=native.find(x=>x.index===pick);
        if(button && (pick===-1 || chosen)){
          const label=pick===-1?'Turn off subtitles':chosen.t.label.trim();
          const menu=()=>Array.from(document.querySelectorAll('[role=dialog] [role=menu]'))
            .find(m=>Array.from(m.children).some(b=>b.textContent.trim()==='Turn off subtitles'));
          if(!label || document.__streambertPicking) return rows();
          document.__streambertPicking=true;
          const mask=document.createElement('style');
          mask.textContent='.MuiDialog-root{opacity:0!important;pointer-events:none!important}';
          document.head.appendChild(mask);
          const finish=()=>{mask.remove();document.__streambertPicking=false;};
          setTimeout(finish,1200);
          if(!menu()) button.click();
          const select=attempt=>{
            const list=menu();
            if(!list && attempt<6) return setTimeout(()=>select(attempt+1),50);
            if(!list) return;
            const items=Array.from(list.children).filter(e=>e.matches('[role=menuitem]'));
            const off=items.findIndex(b=>b.textContent.trim()==='Turn off subtitles');
            const row=items.find((b,i)=>i>=off && b.textContent.trim()===label);
            if(off>=0 && row && v.isConnected) row.click();
            else list.dispatchEvent(new KeyboardEvent('keydown',{key:'Escape',bubbles:true}));
          };
          setTimeout(()=>select(0),25);
        }
        return rows();
      }
      // Vidrift loads cues only when its own subtitle menu selects a track.
      // Only match subtitle labels, never upload, sync, or other player actions.
      if(location.hostname==='embed.vidrift.net'){
        const panel=Array.from(document.querySelectorAll('.subtitle-view')).find(p=>
          p.querySelector('.subs-title')?.textContent.trim()==='Subtitles');
        if(panel){
          const buttons=()=>Array.from(panel.querySelectorAll('button.panel-item'));
          const label=b=>b.innerText.trim();
          const off=buttons().find(b=>label(b)==='Off');
          const rows=()=>{
            const choices=buttons().filter(b=>b.parentElement!==panel &&
              native.some(x=>x.t.label && x.t.label.trim()===label(b)));
            return choices.map((b,i)=>{
              const title=label(b), lang=native.find(x=>x.t.label.trim()===title).t.language;
              const duplicate=choices.slice(0,i).some(other=>label(other)===title);
              return {b,index:500+i,title:duplicate?title+' (alternate)':title,
                lang:duplicate?'':lang,active:b.classList.contains('active')};
            });
          };
          const options=rows();
          if(off && options.length){
            const btn=pick===-1?off:options.find(x=>x.index===pick)?.b;
            if(btn && !btn.classList.contains('active')) btn.click();
            return rows().map(({b,...item})=>item);
          }
        }
      }
      if(pick>=500) return [];
      const custom=captions(player && player.textTracks);
      const tracks=custom.length && custom.length>=native.length ? custom : native;
      if(pick!==null && (pick===-1 || tracks.some(x=>x.index===pick))){
        tracks.forEach(x=>x.t.mode=x.index===pick?'showing':'disabled');
      }
      return tracks.map(x=>({index:x.index,title:x.t.label,lang:x.t.language,active:x.t.mode==='showing'}));
    })()
    """
}

internal data class Cue(val start: Long, val end: Long, val text: String)

internal class SubtitleFile private constructor(private val cues: List<Cue>) {
    fun at(ms: Long): String {
        val i = cues.binarySearchBy(ms) { it.start }.let { if (it >= 0) it else -it-2 }
        if (i < 0) return ""
        return cues[i].takeIf { ms < it.end }?.text.orEmpty()
    }

    companion object {
        private val timestamp = Regex("""(?:(\d{1,3}):)?(\d\d):(\d\d)[,.](\d{3})""")
        private fun millis(match: MatchResult): Long {
            val (h,m,s,ms) = match.destructured
            return ((h.toLongOrNull() ?: 0L)*3600 + m.toLong()*60 + s.toLong())*1000 + ms.toLong()
        }
        fun parse(source: String): SubtitleFile {
            val rows = source.removePrefix("\uFEFF").replace("\r\n","\n").replace('\r','\n')
                .split(Regex("\n[ \\t]*\n")).mapNotNull { block ->
                    val lines = block.trim().lines()
                    val at = lines.indexOfFirst { it.contains("-->") }
                    if (at !in 0..1) return@mapNotNull null
                    val times = timestamp.findAll(lines[at]).take(2).map(::millis).toList()
                    val text = lines.drop(at+1).joinToString("\n").take(1000)
                        .replace(Regex("<[^>]+>"), "").replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">").trim()
                    if (times.size != 2 || times[1] <= times[0] || text.isEmpty()) null
                    else Cue(times[0],times[1],text)
                }.sortedBy { it.start }
            require(rows.isNotEmpty())
            return SubtitleFile(rows)
        }

        fun read(resolver: ContentResolver, uri: Uri): SubtitleFile {
            require(uri.scheme == "content")
            return requireNotNull(resolver.openInputStream(uri)).bufferedReader(Charsets.UTF_8).use {
                val text = StringBuilder()
                val chunk = CharArray(4096)
                while (true) {
                    val count = it.read(chunk)
                    if (count < 0) break
                    require(text.length + count <= 2_000_000)
                    text.append(chunk, 0, count)
                }
                parse(text.toString())
            }
        }
    }
}

internal fun captionChoice(tracks: List<CaptionTrack>, preference: String?, preferredTitle: String? = null): Int? {
    if (preference == null) return null
    if (preference == "off") return -1
    // Vidfast can auto-select "English" even when "English (full)" was requested.
    if (preferredTitle != null) tracks.firstOrNull {
        it.title == preferredTitle && it.preference == preference
    }?.let { return it.index }
    // Keep an explicitly selected translation when several tracks share a language.
    tracks.firstOrNull { it.active && it.preference == preference }?.let { return it.index }
    tracks.firstOrNull { it.preference == preference }?.let { return it.index }
    val language = Locale.forLanguageTag(languageKey(preference)).language
    if (language.isBlank()) return null
    return tracks.firstOrNull {
        languageKey(it.language) == language || Locale.forLanguageTag(it.language).language == language ||
            it.title.equals(Locale.forLanguageTag(language).getDisplayLanguage(Locale.ENGLISH), true)
    }?.index
}
