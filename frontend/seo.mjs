import { readFileSync,writeFileSync,readdirSync,existsSync } from 'node:fs';
import { join } from 'node:path';

const root=process.argv[2] || 'dist/aara-wellness/browser';
const domain=(process.env.PUBLIC_SITE_URL||'').trim().replace(/\/$/,'');
if(domain && !/^https:\/\/[a-zA-Z0-9.-]+$/.test(domain)) throw Error('Set PUBLIC_SITE_URL to an HTTPS origin');
const pages=[];
for (const file of readdirSync(root,{recursive:true})) {
  if(!/(^|[\\/])index\.html$/.test(file)) continue;
  const relativeUrl=file.replaceAll('\\','/').replace(/index\.html$/,'');
  const path=join(root,file);
  let html=readFileSync(path,'utf8');
  if(!domain || /^(admin|student-login|start)\//.test(relativeUrl)) {
    html=html.replace('</head>','<meta name="robots" content="noindex"></head>');
  } else {
    const url=domain+'/'+relativeUrl;
    const slug=relativeUrl.split('/')[1];
    const photo=relativeUrl.startsWith('programmes/') && existsSync(join(root,'photos',slug+'.webp'))?slug:'hero';
    const image=domain+'/photos/'+photo+'.webp';
    const schema={'@context':'https://schema.org','@type':relativeUrl?'WebPage':'WebSite',
      name:html.match(/<title>([^<]+)<\/title>/)?.[1] || 'AĀRA Wellness',url,image};
    html=html.replace('content="photos/hero.webp"','content="'+image+'"')
      .replace('</head>','<link rel="canonical" href="'+url+'"><meta property="og:url" content="'+url+'">'+
      '<script type="application/ld+json">'+JSON.stringify(schema).replaceAll('<','\\u003c')+'</script></head>');
    pages.push('<url><loc>'+url+'</loc></url>');
  }
  html=html.replace('</head>','<link rel="manifest" href="/api/app.webmanifest"><link rel="apple-touch-icon" href="/api/icon/192"></head>');
  if(process.env.STUDIO_LIVE==='1'){
    const programme=relativeUrl.startsWith('programmes/')?relativeUrl.split('/')[1]:'';
    const head='<!--# include virtual="/api/metadata?programme='+programme+'" -->';
    html=html.replace(/<title>[\s\S]*?<\/title>/i,head)
      .replace(/<meta (name="description"|property="og:(title|description|image)")[^>]*>/gi,'')
      .replace(/<script type="application\/ld\+json">[\s\S]*?<\/script>/g,'')
      .replace(/<link [^>]*as="image"[^>]*>/gi,'')
      .replace(/(<app-root\b[^>]*>)[\s\S]*?<\/app-root>/i,'$1</app-root>');
    if(!html.includes(head)) throw Error('Missing studio metadata include');
  }
  writeFileSync(path,html);
}
if(domain) {
  if(!pages.length) throw Error('Expected prerendered pages');
  writeFileSync(join(root,'sitemap.xml'),'<urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">'+pages.join('')+'</urlset>');
}
writeFileSync(join(root,'robots.txt'),domain?'User-agent: *\nAllow: /\nSitemap: '+domain+'/sitemap.xml\n':'User-agent: *\nDisallow: /\n');
