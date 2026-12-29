package tv.streambert

// One stylesheet per document covers late inserts and seek-time re-renders.
// On older WebViews without :has(), apply only the leaf rules.
internal const val PLAYER_AD_STYLE = """
(function(){
  if (!document.head || document.getElementById('streambert-ad-style')) return;
  const style = document.createElement('style');
  style.id = 'streambert-ad-style';
  const hide = '{display:none!important;pointer-events:none!important}';
  const vidfast = location.hostname === 'vidfast.vc';
  const leaves = ['iframe[title="advertisement" i]', 'iframe[id^="google_ads_iframe"]',
    'iframe[src*="//googleads.g.doubleclick.net/"]', 'ins.adsbygoogle'];
  if (vidfast) leaves.push('iframe[title="ad" i]', 'iframe[data-ad-slot]');
  style.textContent = leaves.join(',') + hide;
  if (CSS.supports('selector(:has(*))')) {
    const ads = ['.ad-overlay','.ad-container','.ads-overlay','.ad-banner','.ad-popup',
      '#ad-overlay','#ad-container','[data-ad-slot]','[aria-label="advertisement" i]'];
    if (vidfast) ads.push('a[target="_blank"][href^="http"]', '[role="dialog"]:has(a[target="_blank"] img)',
      '[role="dialog"]:has(iframe[title="advertisement" i])');
    const protectedNodes = 'video,audio,track,media-captions,.captions,.subtitles,.caption-overlay,' +
      '[data-captions],[class*="subtitle" i],[class*="caption" i],[role="alert"],[role="status"]';
    style.textContent += 'html body :is(' + ads.join(',') + '):not(' + protectedNodes +
      '):not(:has(' + protectedNodes + '))' + hide;
  }
  document.head.appendChild(style);
})()
"""

// Runs inside the same document as the video we already control. Keep the original video,
// player logic and text tracks intact. Some players rebuild their toolbar on every seek.
internal const val TV_VIDEO_CONTROLS = """
try {
  if (v.controls) v.controls = false;
  if (document.__streambertVideo !== v) {
    if (document.__streambertCleanup) document.__streambertCleanup();
    const toolbar = [
      'media-controls','media-control-bar','.vds-controls','.vds-gestures',
      '.jw-controls','.jw-controls-backdrop','.vjs-control-bar','.vjs-big-play-button',
      '.plyr__controls','.plyr__control--overlaid','.shaka-controls-container',
      '.player-controls','.video-controls','[role="toolbar"]'
    ].join(',');
    const buttons = [
      'button','[role="button"]','[role="slider"]','input[type="range"]',
      'svg[data-icon]','svg.lucide','[aria-label*="fullscreen" i]'
    ].join(',');
    const keep = [
      'video','[role="alert"]','[role="dialog"]','[role="status"]',
      'media-captions','.vds-captions','.jw-captions','.plyr__captions',
      '.vjs-text-track-display','.shaka-text-container','[data-captions]',
      '.caption-overlay','.captions','.subtitles','.vf-subtitles','[class*="subtitle-text" i]','[class*="caption-text" i]'
    ].join(',');
    const hidden = new Map();
    function hide(el) {
      if (el.style.opacity !== '0') el.style.setProperty('opacity','0','important');
      if (el.style.pointerEvents !== 'none') el.style.setProperty('pointer-events','none','important');
    }
    const styles = new MutationObserver(changes => {
      for (const change of changes) if (hidden.has(change.target)) hide(change.target);
    });
    function restore(el, old) {
      for (const [name,value,priority] of old) el.style.setProperty(name,value,priority);
    }
    function suppress(el, targets) {
      if (el.matches(keep)) return;
      const known = el.matches(toolbar) || el.querySelector(toolbar);
      if (!known && !el.matches(buttons) && !el.querySelector(buttons)) return;
      if (el.querySelector(keep)) {
        for (const child of el.children) suppress(child,targets);
      } else {
        if (!known) {
          const box = el.getBoundingClientRect(), video = v.getBoundingClientRect();
          if (box.width && box.height && (box.bottom <= video.top || box.top >= video.bottom ||
              box.right <= video.left || box.left >= video.right)) return;
        }
        targets.add(el);
      }
    }
    function refresh() {
      const targets = new Set();
      // Only examine branches beside the video, never hide its ancestors.
      for (let node = v; node && node !== document.body; node = node.parentElement) {
        if (!node.parentElement) break;
        for (const sibling of node.parentElement.children) {
          if (sibling !== node) suppress(sibling,targets);
        }
      }
      styles.disconnect();
      for (const [el,old] of hidden) {
        if (!targets.has(el)) { restore(el,old); hidden.delete(el); }
      }
      for (const el of targets) {
        if (!hidden.has(el)) hidden.set(el,['opacity','pointer-events'].map(name =>
          [name,el.style.getPropertyValue(name),el.style.getPropertyPriority(name)]));
        hide(el);
        styles.observe(el,{attributes:true,attributeFilter:['style']});
      }
    }
    function cleanup() {
      observer.disconnect();
      styles.disconnect();
      for (const [el,old] of hidden) restore(el,old);
      document.__streambertVideo = null;
      document.__streambertCleanup = null;
    }
    const observer = new MutationObserver(changes => {
      if (!v.isConnected) return cleanup();
      if (v.controls) v.controls = false;
      if (changes.some(c => [...c.addedNodes,...c.removedNodes].some(n => n.nodeType === 1))) refresh();
    });
    refresh();
    observer.observe(document.body,{childList:true,subtree:true});
    observer.observe(v,{attributes:true,attributeFilter:['controls']});
    document.__streambertCleanup = cleanup;
    document.__streambertVideo = v;
  }
} catch (_) {}
"""
