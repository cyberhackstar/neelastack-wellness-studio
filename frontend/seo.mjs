import { readFileSync,writeFileSync,readdirSync,existsSync } from 'node:fs';
import { join } from 'node:path';

const root='dist/aara-wellness/browser';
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
  writeFileSync(path,html);
}
if(domain) {
  if(!pages.length) throw Error('Expected prerendered pages');
  writeFileSync(join(root,'sitemap.xml'),'<urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">'+pages.join('')+'</urlset>');
}
writeFileSync(join(root,'robots.txt'),domain?'User-agent: *\nAllow: /\nSitemap: '+domain+'/sitemap.xml\n':'User-agent: *\nDisallow: /\n');
