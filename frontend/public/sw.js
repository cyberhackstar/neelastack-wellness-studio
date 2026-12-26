// Never persist pages, credentials, API responses or purchased media.
self.addEventListener('fetch',event=>{
  if(event.request.mode==='navigate') event.respondWith(fetch(event.request).catch(()=>
    new Response('<h1>You are offline</h1><p>Reconnect and reload to see your classes.</p>',
      {headers:{'Content-Type':'text/html; charset=utf-8','Cache-Control':'no-store'}})));
});
