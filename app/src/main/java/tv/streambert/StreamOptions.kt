package tv.streambert

import org.json.JSONArray

internal data class StreamOption(val label: String, val selected: Boolean)

internal fun streamOptions(raw: String?): List<StreamOption> = runCatching {
    val list = JSONArray(raw ?: "[]")
    (0 until minOf(list.length(), 64)).map {
        val item = list.getJSONObject(it)
        val name = item.getString("label").trim().take(48)
        require(name.isNotEmpty())
        StreamOption(name, item.optBoolean("selected"))
    }
}.getOrDefault(emptyList())

// Keep page-owned labels out of executable JavaScript. Only select a button from the
// same menu that supplied the choices, and reject a stale index if the list changes.
internal fun streamMenuScript(audio: Boolean, pick: Int? = null): String {
    require(pick == null || pick in 0..63)
    return """
    (function(){
      if(location.hostname!=='embed.vidrift.net') return [];
      const audio=$audio, pick=$pick;
      const text=b=>b.innerText.trim();
      const menu=audio ?
        Array.from(document.querySelectorAll('.settings-view')).find(p=>
          p.querySelector('.subs-head')?.textContent.trim()==='Audio track') :
        Array.from(document.querySelectorAll('.panel')).find(p=>
          p.firstElementChild?.classList.contains('panel-header') && text(p.firstElementChild)==='Provider');
      if(!menu) return [];
      const buttons=[];
      if(audio){
        buttons.push(...menu.querySelectorAll('button.panel-item'));
      }else{
        for(const child of Array.from(menu.children).slice(1)){
          if(!child.matches('button.panel-item')) break;
          buttons.push(child);
        }
      }
      const labels=buttons.map(text);
      const id=JSON.stringify([audio,labels]);
      if(pick===null){
        document.__streambertMenu=id;
      }else{
        if(document.__streambertMenu!==id || !buttons[pick] || buttons[pick].disabled) return [];
        if(!buttons[pick].classList.contains('active')) buttons[pick].click();
      }
      return buttons.map((b,i)=>({label:labels[i],selected:b.classList.contains('active')}));
    })()
    """
}

// Compare language names and tags locally. Never send provider labels back as script.
internal fun languageKey(value: String): String {
    val lower = value.trim().lowercase(java.util.Locale.ROOT)
    val base = lower.substringBefore('-')
    return subtitleLanguages.entries.firstOrNull {
        it.key == base || it.value.equals(lower, true)
    }?.key ?: lower
}

internal fun preferredAudio(options: List<StreamOption>, preference: String): Int? {
    val key = languageKey(preference)
    if (key.isBlank() || options.any { it.selected && languageKey(it.label) == key }) return null
    return options.indices.singleOrNull { languageKey(options[it].label) == key }
}
