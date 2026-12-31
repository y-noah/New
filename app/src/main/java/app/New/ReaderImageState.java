package app.New;

import org.json.JSONObject;

/** Fixed native-owned DOM update for our escaped reader, never source scripts. */
final class ReaderImageState {
    private ReaderImageState(){}
    static String settle(String page,String failedUrl){
        return "(()=>{const page="+JSONObject.quote(page)+",failed="+(failedUrl==null?"null":JSONObject.quote(failedUrl))+";"+"""
            if(location.href.split('#')[0]!==page.split('#')[0])return 0;
            const settle=(target)=>{
            const images=Array.from(document.querySelectorAll('figure > a > img'));
            const broken=images.filter(i=>i.complete&&i.naturalWidth===0&&!i.closest('figure').classList.contains('image-unavailable')&&
              (!target||i.src===target||i.getAttribute('src')===target));
            if(!broken.length)return 0;
            const anchor=Array.from(document.querySelectorAll('p[data-reading-anchor]')).find(p=>{
              const r=p.getBoundingClientRect();return r.height>0&&r.bottom>0&&r.top<innerHeight;
            });
            const before=anchor?anchor.getBoundingClientRect().top:0;
            for(const image of broken){
              const figure=image.closest('figure'),action=figure.querySelector('.image-open');
              if(!action)continue;
              // Reinserted gallery images may have had their old WebView request cancelled.
              // Give a still-visible image one fresh attempt through the same reader owner.
              const src=image.getAttribute('src');
              if(src&&(src.startsWith('https://tiebapic.baidu.com/forum/')||src.startsWith('https://imgsrc.baidu.com/forum/'))){
                if(image.__pendingRetry===src)continue;
                if(image.__retried!==src){
                  image.__pendingRetry=src;
                  setTimeout(()=>{
                    image.__pendingRetry=null;
                    if(!image.isConnected||location.href.split('#')[0]!==page.split('#')[0]||image.getAttribute('src')!==src||!image.complete||image.naturalWidth)return;
                    image.__retried=src;
                    image.src=src;
                  },120);
                  continue;
                }
              }
              figure.classList.add('image-unavailable');
              action.textContent='图片未加载 · 查看大图';
              action.setAttribute('aria-label','图片未加载，打开大图后可重试');
            }
            if(anchor){const shift=anchor.getBoundingClientRect().top-before;if(Math.abs(shift)>.5)scrollBy(0,shift);}
            return broken.length;
            };
            // WebView may notify native code before the image's DOM failure state
            // is committed. Lazy images also fail after onPageFinished. Observe the
            // actual DOM error once per document rather than polling or reloading.
            if(!document.__quietImageErrors){
              document.__quietImageErrors=true;
              document.addEventListener('error',event=>{
                const image=event.target;
                if(image instanceof HTMLImageElement&&image.matches('figure > a > img'))
                  requestAnimationFrame(()=>settle(image.src));
              },true);
            }
            return settle(failed);
            })()
            """;
    }
}
