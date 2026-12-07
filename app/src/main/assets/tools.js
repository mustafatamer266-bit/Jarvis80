"use strict";
/* =====================================================================
   JARVIS 8.1 TELEFON BEYNI
   - Gemini'ye arac (function calling) tanimlari
   - Telefon araclari: Native.tool(...) ile Kotlin tarafinda calisir
   - Bellek, notlar, gorevler, hatirlaticilar, harcamalar, beceriler: telefonda saklanir
   ===================================================================== */

/* ---------- kalici veri ---------- */
const jget=(k,d)=>{try{const v=store.get(k);return v?JSON.parse(v):d}catch(e){return d}};
const jset=(k,v)=>store.set(k,JSON.stringify(v));
const nowStr=()=>new Date().toLocaleString("tr-TR",{weekday:"long",year:"numeric",month:"long",day:"numeric",hour:"2-digit",minute:"2-digit"});
const tarih=t=>new Date(t).toLocaleString("tr-TR",{day:"2-digit",month:"2-digit",year:"numeric",hour:"2-digit",minute:"2-digit"});
const norm=s=>String(s||"").toLocaleLowerCase("tr");

/* ---------- native arac koprusu ---------- */
const _pending={};let _tid=0;
function nativeTool(name,args){
  if(!hasNative)return Promise.resolve("Bu araç yalnızca telefona kurulu uygulamada çalışır.");
  return new Promise(res=>{
    const id="t"+(++_tid);_pending[id]=res;
    setTimeout(()=>{if(_pending[id]){delete _pending[id];res("Zaman aşımı: araç yanıt vermedi.")}},45000);
    Native.tool(id,name,JSON.stringify(args||{}));
  });
}
const _onNative0=window.onNative;
window.onNative=(t,d)=>{
  if(t==="toolResult"){const f=_pending[d.id];if(f){delete _pending[d.id];f(d.r)}}
  else if(t==="resume"){if(typeof refreshYetki==="function")refreshYetki()}
  else if(t==="permissions"){if(typeof refreshYetki==="function")refreshYetki()}
  else _onNative0&&_onNative0(t,d);
};

/* ---------- Gemini cagrisi (model bulunamazsa uygun modeli kendisi secer) ---------- */
async function gcall(body,model){
  const c=cfg(),key=store.get("key"),m=model||c.model;
  const go=mm=>fetch(`https://generativelanguage.googleapis.com/v1beta/models/${mm}:generateContent?key=${encodeURIComponent(key)}`,
    {method:"POST",headers:{"Content-Type":"application/json"},body:JSON.stringify(body)});
  let r=await go(m);
  if(r.status===404&&!model){
    const nm=await pickModel(key);
    if(nm&&nm!==m){c.model=nm;saveCfg(c);r=await go(nm)}
  }
  if(!r.ok){const e=await r.text();throw new Error(r.status===429?"Kota doldu, biraz sonra tekrar dene.":"Hata "+r.status+": "+e.slice(0,160))}
  return r.json();
}
async function pickModel(key){
  try{
    const j=await (await fetch(`https://generativelanguage.googleapis.com/v1beta/models?pageSize=200&key=${encodeURIComponent(key)}`)).json();
    const names=(j.models||[]).filter(m=>(m.supportedGenerationMethods||[]).includes("generateContent")).map(m=>m.name.replace("models/",""));
    const flash=names.filter(n=>/^gemini-[\d.]+-flash$/.test(n)).sort((a,b)=>parseFloat(b.split("-")[1])-parseFloat(a.split("-")[1]));
    return flash[0]||names.find(n=>n==="gemini-flash-latest")||names.find(n=>/flash/.test(n)&&!/tts|image|live|audio|embed/.test(n))||null;
  }catch(e){return null}
}
const textOf=j=>(j.candidates?.[0]?.content?.parts||[]).filter(p=>p.text&&!p.thought).map(p=>p.text).join("").trim();

/* ---------- arac tanimlari ---------- */
const DECLS=[];const JS={};
function T(name,description,params,fn){
  const properties={},required=[];
  for(const k in (params||{})){let [type,desc,req,en]=params[k];properties[k]={type,description:desc};if(en)properties[k].enum=en;if(req)required.push(k)}
  const d={name,description};
  if(Object.keys(properties).length)d.parameters={type:"OBJECT",properties,required};
  DECLS.push(d);if(fn)JS[name]=fn;
}
const S="STRING",N="NUMBER",B="BOOLEAN",I="INTEGER";

/* === iletisim === */
T("arama_yap","Telefonla sesli arama başlatır. Rehberdeki ad ya da numara verilebilir.",{kisi:[S,"Rehber adı veya telefon numarası",1]});
T("sms_gonder","SMS gönderir.",{kisi:[S,"Rehber adı veya numara",1],metin:[S,"Mesaj",1]});
T("sms_oku","Gelen kutusundaki son SMS'leri okur.",{adet:[I,"Kaç mesaj (varsayılan 5)"]});
T("rehber_ara","Rehberde kişi arar, numaralarını döndürür.",{isim:[S,"Aranacak ad (boşsa ilk kişiler)"]});
T("arama_gecmisi","Son gelen, giden ve cevapsız aramaları listeler.",{adet:[I,"Kaç kayıt"]});
T("whatsapp_mesaj","WhatsApp'tan mesaj gönderir.",{kisi:[S,"Rehber adı veya numara",1],metin:[S,"Mesaj",1]});
T("eposta_yaz","E-posta taslağı açar.",{alici:[S,"E-posta adresi",1],konu:[S,"Konu"],metin:[S,"İçerik"]});
/* === uygulamalar ve telefon kontrolu === */
T("uygulama_ac","Telefonda yüklü bir uygulamayı adıyla açar (ör. YouTube, Kamera, Instagram, Spotify).",{ad:[S,"Uygulama adı",1]});
T("uygulama_listele","Telefonda yüklü uygulamaların adlarını listeler.");
T("telefon_kontrol","Telefon ekranını kontrol eder: başka uygulamaların ekranını okur, ekrandaki bir yazıya/düğmeye dokunur, yazı alanına yazar, kaydırır, sistem tuşlarına basar. Başka uygulamalarda çok adımlı işler için önce ekrani_oku, sonra dokun/yaz kullan.",
  {islem:[S,"Yapılacak işlem",1,["ekrani_oku","dokun","yaz","kaydir_asagi","kaydir_yukari","kaydir_sola","kaydir_saga","geri","ana_ekran","son_uygulamalar","bildirim_paneli","hizli_ayarlar","ekran_goruntusu","ekrani_kilitle","guc_menusu","jarvise_don"]],
   metin:[S,"dokun için ekrandaki yazı; yaz için yazılacak metin"]});
T("ayar_ac","Telefonun bir ayar sayfasını açar.",{sayfa:[S,"Sayfa",1,["wifi","internet","mobil_veri","bluetooth","konum","ekran","ses","pil","depolama","uygulamalar","ucak_modu","erisilebilirlik","bildirim_erisimi","hotspot","tarih_saat","guvenlik","nfc","genel"]]});
T("bildirimleri_oku","Telefondaki bekleyen bildirimleri okur.",{adet:[I,"Kaç bildirim"]});
T("bildirim_goster","Telefonda bildirim gösterir.",{baslik:[S,"Başlık"],metin:[S,"Metin",1]});
T("yetki_durumu","JARVIS'e verilmiş ve eksik telefon yetkilerini döndürür.");
/* === donanim === */
T("fener","Telefonun fenerini açar ya da kapatır.",{ac:[B,"true aç, false kapat",1]});
T("ses_ayarla","Ses düzeyini yüzde olarak ayarlar.",{yuzde:[I,"0-100",1],tur:[S,"Hangi ses",0,["medya","zil","alarm","bildirim","arama"]]});
T("zil_modu","Telefonu sessize, titreşime ya da normale alır.",{mod:[S,"Mod",1,["sessiz","titresim","normal"]]});
T("parlaklik_ayarla","Ekran parlaklığını yüzde olarak ayarlar.",{yuzde:[I,"1-100",1]});
T("pil_durumu","Pil yüzdesi, şarj durumu ve sıcaklığı.");
T("cihaz_bilgisi","Telefon modeli, Android sürümü, depolama, RAM, pil ve ağ özeti.");
T("ag_bilgisi","İnternet bağlantı türü, Wi-Fi adı, yerel IP.");
T("konum_al","Telefonun şu anki konumunu (enlem, boylam, adres) döndürür.");
T("titret","Telefonu titreştirir.",{ms:[I,"Süre (milisaniye)"]});
T("muzik_kontrol","Çalan müziği/videoyu kontrol eder.",{islem:[S,"İşlem",1,["oynat_duraklat","oynat","durdur","sonraki","onceki"]]});
/* === saat / takvim === */
T("alarm_kur","Telefonun saat uygulamasında alarm kurar.",{saat:[I,"0-23",1],dakika:[I,"0-59",1],etiket:[S,"Alarm adı"]});
T("zamanlayici_kur","Geri sayım zamanlayıcısı başlatır.",{saniye:[I,"Süre (saniye)",1],etiket:[S,"Ad"]});
T("takvim_ekle","Takvime etkinlik ekler.",{baslik:[S,"Başlık",1],tarih_saat:[S,"Yerel tarih-saat, biçim YYYY-MM-DDTHH:MM",1],sure_dk:[I,"Süre (dakika)"],yer:[S,"Yer"]},
  a=>{const t=Date.parse(a.tarih_saat);if(isNaN(t))return "Tarih anlaşılamadı.";return nativeTool("takvim_ekle",{baslik:a.baslik,baslangic_ms:t,sure_dk:a.sure_dk||60,yer:a.yer||""})});
T("takvim_oku","Takvimdeki yaklaşan etkinlikleri okur.",{gun:[I,"Kaç gün ileriye bakılsın (varsayılan 2)"]});
/* === internet === */
T("internette_ara","Google'da güncel bilgi arar ve özetini döndürür (haber, skor, fiyat, kişi, olay, her türlü güncel soru). Bilmediğin ya da güncel olabilecek her şeyde bunu kullan.",{sorgu:[S,"Arama sorgusu",1]},
  async a=>{const j=await gcall({contents:[{role:"user",parts:[{text:a.sorgu+"\n\nGüncel bilgiyle, Türkçe, kısa ve net yanıtla. Bugün: "+nowStr()}]}],tools:[{google_search:{}}]});return textOf(j)||"Sonuç bulunamadı."});
T("haberler","Güncel haber başlıklarını getirir.",{konu:[S,"Konu (boşsa gündem)"]},
  async a=>{const u=a.konu?`https://news.google.com/rss/search?q=${encodeURIComponent(a.konu)}&hl=tr&gl=TR&ceid=TR:tr`:"https://news.google.com/rss?hl=tr&gl=TR&ceid=TR:tr";
    const x=await nativeTool("http_get",{url:u});const d=new DOMParser().parseFromString(x,"text/xml");
    const it=[...d.querySelectorAll("item")].slice(0,10).map(i=>"- "+(i.querySelector("title")?.textContent||""));return it.length?it.join("\n"):"Haber alınamadı."});
T("hava_durumu","Bir şehrin güncel havasını ve birkaç günlük tahminini verir.",{sehir:[S,"Şehir adı (boşsa telefonun konumu)"],gun:[I,"Kaç gün (1-7)"]},
  async a=>{let lat,lon,ad=a.sehir;
    if(a.sehir){const g=await (await fetch(`https://geocoding-api.open-meteo.com/v1/search?count=1&language=tr&name=${encodeURIComponent(a.sehir)}`)).json();if(!g.results?.length)return "Şehir bulunamadı.";lat=g.results[0].latitude;lon=g.results[0].longitude;ad=g.results[0].name}
    else{const k=await nativeTool("konum_al",{});const m=/Enlem ([\-\d.]+), boylam ([\-\d.]+)/.exec(k);if(!m)return k;lat=m[1];lon=m[2];ad="bulunduğunuz konum"}
    const n=Math.min(7,Math.max(1,a.gun||3));
    const w=await (await fetch(`https://api.open-meteo.com/v1/forecast?latitude=${lat}&longitude=${lon}&current=temperature_2m,apparent_temperature,relative_humidity_2m,wind_speed_10m,weather_code&daily=temperature_2m_max,temperature_2m_min,precipitation_probability_max,weather_code&timezone=auto&forecast_days=${n}`)).json();
    const kod=c=>c===0?"açık":c<4?"parçalı bulutlu":c<50?"sisli":c<70?"yağmurlu":c<80?"karlı":c<95?"sağanak":"fırtınalı";
    let s=`${ad}: şu an ${w.current.temperature_2m}°C (hissedilen ${w.current.apparent_temperature}°C), ${kod(w.current.weather_code)}, nem %${w.current.relative_humidity_2m}, rüzgâr ${w.current.wind_speed_10m} km/sa.`;
    w.daily.time.forEach((d,i)=>s+=`\n${d}: ${w.daily.temperature_2m_min[i]}–${w.daily.temperature_2m_max[i]}°C, ${kod(w.daily.weather_code[i])}, yağış olasılığı %${w.daily.precipitation_probability_max[i]}`);return s});
T("doviz_cevir","Para birimi çevirir (güncel kur).",{miktar:[N,"Miktar",1],kaynak:[S,"Kaynak para birimi kodu, ör. USD",1],hedef:[S,"Hedef para birimi kodu, ör. TRY",1]},
  async a=>{const j=await (await fetch("https://open.er-api.com/v6/latest/"+encodeURIComponent(String(a.kaynak).toUpperCase()))).json();const r=j.rates?.[String(a.hedef).toUpperCase()];
    return r?`${a.miktar} ${a.kaynak.toUpperCase()} = ${(a.miktar*r).toFixed(2)} ${a.hedef.toUpperCase()} (kur ${r})`:"Kur bulunamadı."});
T("kripto_fiyat","Kripto para fiyatını verir.",{coin:[S,"Coin kimliği, ör. bitcoin, ethereum",1]},
  async a=>{const id=norm(a.coin).replace(/\s+/g,"-");const j=await (await fetch(`https://api.coingecko.com/api/v3/simple/price?ids=${encodeURIComponent(id)}&vs_currencies=usd,try&include_24hr_change=true`)).json();
    const c=j[id];return c?`${id}: ${c.usd} USD, ${c.try} TL, 24 saatlik değişim %${(c.usd_24h_change||0).toFixed(2)}`:"Coin bulunamadı."});
T("wiki_ozet","Vikipedi'den bir konunun özetini getirir.",{baslik:[S,"Konu",1]},
  async a=>{const r=await fetch("https://tr.wikipedia.org/api/rest_v1/page/summary/"+encodeURIComponent(a.baslik));if(!r.ok)return "Vikipedi'de bulunamadı.";const j=await r.json();return j.extract||"Özet yok."});
T("web_sayfasi_oku","Bir web adresinin yazı içeriğini okur.",{url:[S,"Adres",1]},
  async a=>{const x=await nativeTool("http_get",{url:a.url});const d=new DOMParser().parseFromString(x,"text/html");d.querySelectorAll("script,style,noscript,svg,nav,footer,header").forEach(e=>e.remove());
    return (d.body?.textContent||x).replace(/\s+/g," ").trim().slice(0,5000)||"İçerik okunamadı."});
T("url_ac","Bir web adresini tarayıcıda açar.",{url:[S,"Adres",1]});
T("web_ara","Telefonun tarayıcısında Google araması açar (kullanıcı sonuçları kendisi görmek isterse).",{sorgu:[S,"Sorgu",1]});
T("youtube_ara","YouTube'da arama açar.",{sorgu:[S,"Aranacak şey",1]});
T("yol_tarifi","Haritada bir hedefe yol tarifi başlatır.",{hedef:[S,"Adres ya da yer adı",1]});
T("haritada_goster","Bir yeri haritada gösterir.",{yer:[S,"Yer",1]});
T("dosya_indir","İnternetten dosyayı telefonun Download/JARVIS klasörüne indirir.",{url:[S,"Dosya adresi",1],dosya_adi:[S,"Kaydedilecek ad"]});
/* === dosyalar === */
T("dosya_listele","Telefon belleğindeki bir klasörün içeriğini listeler.",{klasor:[S,"Klasör yolu, ör. Download, DCIM/Camera (boşsa ana klasör)"]});
T("dosya_oku","Bir metin dosyasını okur.",{yol:[S,"Dosya yolu",1]});
T("dosya_yaz","Bir metin dosyası yazar.",{yol:[S,"Dosya yolu",1],icerik:[S,"İçerik",1],ekle:[B,"true ise sonuna ekler"]});
T("dosya_sil","Dosya ya da klasör siler. Silmeden önce kullanıcıdan onay al.",{yol:[S,"Yol",1]});
T("dosya_tasi","Dosyayı taşır ya da yeniden adlandırır.",{kaynak:[S,"Kaynak",1],hedef:[S,"Hedef",1]});
T("dosya_kopyala","Dosya ya da klasör kopyalar.",{kaynak:[S,"Kaynak",1],hedef:[S,"Hedef",1]});
T("klasor_olustur","Klasör oluşturur.",{yol:[S,"Klasör yolu",1]});
T("dosya_ara","Telefon belleğinde ada göre dosya arar.",{ad:[S,"Dosya adının bir parçası",1]});
/* === pano / paylasim === */
T("pano_kopyala","Metni panoya kopyalar.",{metin:[S,"Metin",1]});
T("pano_oku","Panodaki metni okur.");
T("paylas","Bir metni paylaşım penceresiyle başka uygulamaya gönderir.",{metin:[S,"Metin",1]});
/* === gorme === */
T("kameraya_bak","Telefonun kamerasından bir kare alır ve ne gördüğünü anlatır. Kullanıcı 'buna bak', 'ne görüyorsun', 'bunu oku' dediğinde kullan.",{soru:[S,"Görüntü hakkında yanıtlanacak soru"],on_kamera:[B,"true ise ön kamera"]},
  async a=>{const v=document.createElement("video");v.muted=true;v.playsInline=true;let s;
    try{s=await navigator.mediaDevices.getUserMedia({video:{facingMode:a.on_kamera?"user":"environment",width:{ideal:1920}},audio:false})}catch(e){return "Kamera açılamadı: "+e.message}
    try{v.srcObject=s;await v.play().catch(()=>{});await new Promise(r=>setTimeout(r,1400));if(!v.videoWidth)return "Kameradan görüntü alınamadı.";
      const b=snap(v).toDataURL("image/jpeg",.85).split(",")[1];
      const j=await gcall({contents:[{role:"user",parts:[{text:(a.soru||"Bu görüntüde ne var? Ayrıntılı ama kısa anlat.")+" Türkçe yanıtla."},{inlineData:{mimeType:"image/jpeg",data:b}}]}]});
      return textOf(j)||"Görüntü yorumlanamadı."}finally{s.getTracks().forEach(t=>t.stop())}});
T("kamera_panelini_ac","Canlı kamera ekranını açar.",null,()=>{openCam();return "Kamera ekranı açıldı."});
T("uc_boyutlu_tarama_ac","3B tarama laboratuvarını açar (nesneyi 3 boyutlu taramak ya da 3B modelleri görmek için).",null,()=>{open3d();return "3B laboratuvarı açıldı."});
T("mod_degistir","Kişiliği JARVIS ya da ULTRON moduna çevirir.",{mod:[S,"Mod",1,["jarvis","ultron"]]},a=>{setTimeout(()=>{mode=a.mod;store.set("mode",a.mod);applyMode()},0);return "Mod değişti: "+a.mod});

/* === bellek (insan beyni katmani) === */
T("hafiza_kaydet","Kullanıcı hakkında kalıcı bir bilgiyi belleğe kaydeder (adı, sevdikleri, yakınları, alışkanlıkları, önemli tarihleri, tercihleri). Kullanıcı kendisiyle ilgili önemli bir şey söylediğinde sormadan kaydet.",{konu:[S,"Kısa başlık",1],detay:[S,"Bilgi",1]},
  a=>{const m=jget("mem",[]);const i=m.findIndex(x=>norm(x.k)===norm(a.konu));const rec={k:a.konu,v:a.detay,t:Date.now()};if(i>=0)m[i]=rec;else m.push(rec);jset("mem",m.slice(-400));return "Belleğe kaydedildi."});
T("hafiza_ara","Bellekte arama yapar.",{sorgu:[S,"Aranacak şey",1]},
  a=>{const q=norm(a.sorgu).split(/\s+/);const m=jget("mem",[]).filter(x=>q.some(w=>norm(x.k+" "+x.v).includes(w)));return m.length?m.slice(-25).map(x=>`${x.k}: ${x.v} (${tarih(x.t)})`).join("\n"):"Bellekte bununla ilgili kayıt yok."});
T("hafiza_sil","Bellekten bir kaydı siler.",{konu:[S,"Silinecek başlık",1]},
  a=>{const m=jget("mem",[]);const n=m.filter(x=>!norm(x.k).includes(norm(a.konu)));jset("mem",n);return (m.length-n.length)+" kayıt silindi."});
/* === notlar / gorevler / gunluk === */
T("not_ekle","Not defterine not ekler.",{metin:[S,"Not",1]},a=>{const l=jget("notes",[]);l.push({x:a.metin,t:Date.now()});jset("notes",l);return "Not alındı."});
T("not_oku","Notları okur.",{son_kac:[I,"Kaç not"]},a=>{const l=jget("notes",[]);return l.length?l.slice(-(a.son_kac||10)).map((n,i)=>`${i+1}. ${n.x} (${tarih(n.t)})`).join("\n"):"Not yok."});
T("not_sil","Metnine göre not siler.",{metin:[S,"Notun bir parçası",1]},a=>{const l=jget("notes",[]);const n=l.filter(x=>!norm(x.x).includes(norm(a.metin)));jset("notes",n);return (l.length-n.length)+" not silindi."});
T("gorev_ekle","Yapılacaklar listesine görev ekler.",{baslik:[S,"Görev",1],oncelik:[S,"Öncelik",0,["düşük","orta","yüksek"]]},a=>{const l=jget("tasks",[]);l.push({x:a.baslik,p:a.oncelik||"orta",d:0,t:Date.now()});jset("tasks",l);return "Görev eklendi."});
T("gorev_listele","Görevleri listeler.",{tamamlananlar:[B,"true ise bitenleri de göster"]},a=>{const l=jget("tasks",[]).filter(x=>a.tamamlananlar||!x.d);return l.length?l.map((x,i)=>`${i+1}. [${x.d?"bitti":x.p}] ${x.x}`).join("\n"):"Bekleyen görev yok."});
T("gorev_tamamla","Bir görevi tamamlandı olarak işaretler.",{gorev:[S,"Görev metninin bir parçası",1]},a=>{const l=jget("tasks",[]);const h=l.find(x=>!x.d&&norm(x.x).includes(norm(a.gorev)));if(!h)return "Görev bulunamadı.";h.d=Date.now();jset("tasks",l);return "Tamamlandı: "+h.x});
T("gunluk_yaz","Günlüğe yazı ekler.",{metin:[S,"Yazı",1],ruh_hali:[S,"Ruh hali"]},a=>{const l=jget("diary",[]);l.push({x:a.metin,m:a.ruh_hali||"",t:Date.now()});jset("diary",l.slice(-500));return "Günlüğe yazıldı."});
T("gunluk_oku","Son günlük yazılarını okur.",{son_kac:[I,"Kaç yazı"]},a=>{const l=jget("diary",[]);return l.length?l.slice(-(a.son_kac||5)).map(n=>`${tarih(n.t)}${n.m?" ["+n.m+"]":""}: ${n.x}`).join("\n"):"Günlük boş."});
T("hedef_ekle","Uzun vadeli hedef ekler.",{baslik:[S,"Hedef",1]},a=>{const l=jget("goals",[]);l.push({x:a.baslik,d:0,t:Date.now()});jset("goals",l);return "Hedef eklendi."});
T("hedef_listele","Hedefleri listeler.",null,()=>{const l=jget("goals",[]);return l.length?l.map(x=>`[${x.d?"başarıldı":"sürüyor"}] ${x.x}`).join("\n"):"Hedef yok."});
T("hedef_tamamla","Bir hedefi başarıldı olarak işaretler.",{hedef:[S,"Hedef metninin bir parçası",1]},a=>{const l=jget("goals",[]);const h=l.find(x=>!x.d&&norm(x.x).includes(norm(a.hedef)));if(!h)return "Hedef bulunamadı.";h.d=Date.now();jset("goals",l);return "Tebrikler, hedef tamamlandı: "+h.x});
T("aliskanlik_isaretle","Bir alışkanlığı bugün için yapıldı olarak işaretler ve seriyi sayar.",{ad:[S,"Alışkanlık adı",1]},
  a=>{const h=jget("habits",{});const k=norm(a.ad),g=new Date().toISOString().slice(0,10);h[k]=h[k]||[];if(!h[k].includes(g))h[k].push(g);jset("habits",h);
    let seri=0;const d=new Date();while(h[k].includes(d.toISOString().slice(0,10))){seri++;d.setDate(d.getDate()-1)}return `${a.ad} işaretlendi. Seri: ${seri} gün, toplam ${h[k].length} gün.`});
T("aliskanlik_ozeti","Alışkanlıkların özetini verir.",null,()=>{const h=jget("habits",{});const k=Object.keys(h);return k.length?k.map(x=>`${x}: ${h[x].length} gün, son ${h[x][h[x].length-1]}`).join("\n"):"Kayıtlı alışkanlık yok."});
/* === hatirlatici === */
T("hatirlatici_ekle","Belirli bir zamanda bildirimle hatırlatma kurar (uygulama kapalıyken de çalışır). dakika_sonra ya da tarih_saat verilmeli.",{metin:[S,"Hatırlatılacak şey",1],dakika_sonra:[N,"Kaç dakika sonra"],tarih_saat:[S,"Yerel tarih-saat, biçim YYYY-MM-DDTHH:MM"]},
  async a=>{let t=a.dakika_sonra?Date.now()+a.dakika_sonra*60000:Date.parse(a.tarih_saat||"");if(!t||isNaN(t))return "Zaman anlaşılamadı.";if(t<Date.now()-1000)return "Bu zaman geçmişte kalıyor.";
    const id=Math.floor(Date.now()/1000)%100000000;const r=await nativeTool("hatirlatici_kur",{id,metin:a.metin,zaman_ms:t});
    if(/^Hatırlatıcı kuruldu/.test(r)){const l=jget("rem",[]);l.push({id,x:a.metin,t});jset("rem",l)}return r});
T("hatirlatici_listele","Bekleyen hatırlatıcıları listeler.",null,()=>{const l=jget("rem",[]).filter(x=>x.t>Date.now());jset("rem",l);return l.length?l.map(x=>`${tarih(x.t)}: ${x.x}`).join("\n"):"Bekleyen hatırlatıcı yok."});
T("hatirlatici_sil","Bir hatırlatıcıyı iptal eder.",{metin:[S,"Hatırlatıcı metninin bir parçası",1]},
  async a=>{const l=jget("rem",[]);const h=l.find(x=>norm(x.x).includes(norm(a.metin)));if(!h)return "Hatırlatıcı bulunamadı.";await nativeTool("hatirlatici_iptal",{id:h.id});jset("rem",l.filter(x=>x!==h));return "İptal edildi: "+h.x});
T("pomodoro_baslat","Odaklanma (pomodoro) zamanlayıcısı başlatır.",{dakika:[I,"Süre (varsayılan 25)"],konu:[S,"Konu"]},a=>nativeTool("zamanlayici_kur",{saniye:(a.dakika||25)*60,etiket:"Pomodoro: "+(a.konu||"Derin çalışma")}));
/* === harcama === */
T("harcama_ekle","Harcama kaydeder.",{tutar:[N,"Tutar (TL)",1],kategori:[S,"Kategori",1],aciklama:[S,"Açıklama"]},a=>{const l=jget("exp",[]);l.push({a:a.tutar,c:a.kategori,x:a.aciklama||"",t:Date.now()});jset("exp",l);return "Harcama kaydedildi."});
T("harcama_ozeti","Bir ayın harcama özetini verir.",{ay:[S,"YYYY-MM (boşsa bu ay)"]},
  a=>{const ay=a.ay||new Date().toISOString().slice(0,7);const l=jget("exp",[]).filter(x=>new Date(x.t).toISOString().slice(0,7)===ay);if(!l.length)return ay+" için harcama yok.";
    const k={};let top=0;l.forEach(x=>{k[x.c]=(k[x.c]||0)+x.a;top+=x.a});return `${ay} toplam ${top.toFixed(2)} TL. `+Object.entries(k).sort((a,b)=>b[1]-a[1]).map(([c,v])=>`${c}: ${v.toFixed(2)}`).join(", ")});
/* === beceriler (ogrenilen komut zincirleri) === */
T("beceri_ogren","Birden çok aracı sırayla çalıştıran yeni bir beceri öğrenir (ör. 'iyi geceler': sessize al, alarm kur, feneri kapat).",{ad:[S,"Beceri adı",1],adimlar_json:[S,'JSON dizi: [{"arac":"zil_modu","args":{"mod":"sessiz"}}, ...]',1]},
  a=>{let st;try{st=JSON.parse(a.adimlar_json)}catch(e){return "Adımlar geçerli JSON değil."}if(!Array.isArray(st)||!st.length)return "Adım listesi boş.";const s=jget("skills",{});s[norm(a.ad)]=st;jset("skills",s);return `Beceri öğrenildi: ${a.ad} (${st.length} adım).`});
T("beceri_calistir","Öğrenilmiş bir beceriyi çalıştırır.",{ad:[S,"Beceri adı",1]},
  async a=>{const st=jget("skills",{})[norm(a.ad)];if(!st)return "Böyle bir beceri yok.";const out=[];for(const s of st){out.push(s.arac+": "+await runTool(s.arac,s.args||{}))}return out.join("\n")});
T("beceri_listele","Öğrenilmiş becerileri listeler.",null,()=>{const s=jget("skills",{});const k=Object.keys(s);return k.length?k.map(x=>`${x} (${s[x].map(y=>y.arac).join(" → ")})`).join("\n"):"Öğrenilmiş beceri yok."});
T("beceri_sil","Bir beceriyi siler.",{ad:[S,"Beceri adı",1]},a=>{const s=jget("skills",{});if(!s[norm(a.ad)])return "Beceri bulunamadı.";delete s[norm(a.ad)];jset("skills",s);return "Silindi."});
T("beyin_ozeti","JARVIS'in bellek, görev, hedef, not ve beceri sayılarının özeti.",null,
  ()=>`Bellek: ${jget("mem",[]).length} kayıt. Not: ${jget("notes",[]).length}. Bekleyen görev: ${jget("tasks",[]).filter(x=>!x.d).length}. Hedef: ${jget("goals",[]).length}. Günlük: ${jget("diary",[]).length} yazı. Beceri: ${Object.keys(jget("skills",{})).length}. Araç sayısı: ${DECLS.length}.`);

async function runTool(name,args){
  try{
    if(JS[name])return String(await JS[name](args||{}));
    if(!DECLS.some(d=>d.name===name))return "Bilinmeyen araç: "+name;
    return String(await nativeTool(name,args||{}));
  }catch(e){return "HATA: "+(e&&e.message||e)}
}

/* ---------- sistem yonergesi ---------- */
const TOOL_GUIDE=`

Bu telefonda çalışıyorsun ve telefonu kullanıcı adına kullanma yetkin var. Kurallar:
- Bir iş istenince anlatma, ilgili aracı çağırıp yap; sonra tek cümleyle sonucu bildir.
- Güncel ya da emin olmadığın her bilgide internette_ara kullan; uydurma.
- Arama yapma, SMS/WhatsApp gönderme ve dosya silme gibi geri alınamaz işlerde kişi ya da içerik belirsizse önce sor; açıksa doğrudan yap.
- Başka uygulamaların içinde iş yapman gerekirse: uygulama_ac, sonra telefon_kontrol ile ekrani_oku, dokun, yaz adımlarını sırayla kullan.
- Bir araç "IZIN GEREKLI" derse kullanıcıya hangi izni vermesi gerektiğini kısaca söyle; izin penceresi zaten açılmıştır.
- Kullanıcı kendisi hakkında kalıcı bir bilgi verirse hafiza_kaydet ile sakla.
- Bilgisayara özgü işler (Windows'u kontrol etme, exe üretme) bu telefonda yoktur; istenirse kibarca belirt.`;
function context(){
  const m=jget("mem",[]).slice(-40).map(x=>`- ${x.k}: ${String(x.v).slice(0,200)}`).join("\n");
  const t=jget("tasks",[]).filter(x=>!x.d).slice(-8).map(x=>"- "+x.x).join("\n");
  return `\n\nŞu an: ${nowStr()}.`+(m?`\n\nKullanıcı hakkında bildiklerin:\n${m}`:"")+(t?`\n\nBekleyen görevler:\n${t}`:"");
}

/* ---------- arac kullanan sohbet dongusu (eski gemini() yerine gecer) ---------- */
gemini=async function(userText,imgB64){
  const parts=[{text:userText}];if(imgB64)parts.push({inlineData:{mimeType:"image/jpeg",data:imgB64}});
  const turn=[{role:"user",parts}];
  const sys=PERSONA[mode]+TOOL_GUIDE+context();
  let text="";
  for(let step=0;step<10;step++){
    const j=await gcall({systemInstruction:{parts:[{text:sys}]},contents:[...history.slice(-12),...turn],
      tools:[{functionDeclarations:DECLS}],generationConfig:{temperature:mode==="ultron"?.8:.6,maxOutputTokens:2048}});
    const ps=j.candidates?.[0]?.content?.parts||[];
    const calls=ps.filter(p=>p.functionCall);
    const tx=ps.filter(p=>p.text&&!p.thought).map(p=>p.text).join("").trim();if(tx)text=tx;
    if(!calls.length)break;
    turn.push({role:"model",parts:ps});
    const resp=[];
    for(const p of calls){
      const fc=p.functionCall;setStatus("İŞLEM: "+fc.name.replace(/_/g," ").toLocaleUpperCase("tr"));targetLevel=.6;
      const r=await runTool(fc.name,fc.args||{});
      resp.push({functionResponse:{name:fc.name,response:{result:String(r).slice(0,6000)}}});
    }
    turn.push({role:"user",parts:resp});text="";
  }
  if(!text)text="Tamamlandı efendim.";
  history.push({role:"user",parts:[{text:userText}]},{role:"model",parts:[{text}]});
  history=history.slice(-40);store.set("hist",JSON.stringify(history));return text;
};

/* ---------- YETKILER paneli ---------- */
document.body.insertAdjacentHTML("beforeend",`
<div class="panel" id="pYetki"><div class="ph">TELEFON YETKİLERİ<span class="ib x" id="yClose">✕</span></div>
 <div class="pb">
  <div class="note" style="margin-top:0">JARVIS'in telefonu senin adına kullanabilmesi için aşağıdaki yetkileri bir kez aç. Yeşil olanlar hazır. Android bu izinleri güvenlik gereği yalnızca senin dokunuşunla açar; her tuş doğru sayfayı kendisi getirir.</div>
  <div id="yList"></div>
  <div class="note">Android 13 ve üstünde Erişilebilirlik ya da Bildirim erişimi "kısıtlanmış ayar" diye gri görünürse: UYGULAMA BİLGİSİ tuşuna bas, sağ üstteki üç noktadan "Kısıtlanmış ayarlara izin ver"i seç, sonra tekrar dene.</div>
  <div class="btn" id="yApp">UYGULAMA BİLGİSİ</div>
  <div class="btn big" id="yDone">TAMAM</div>
 </div></div>`);
const YETKI=[["temel","TEMEL İZİNLER","Mikrofon, kamera, rehber, arama, SMS, konum, takvim, bildirim"],
 ["erisilebilirlik","EKRAN KONTROLÜ (ERİŞİLEBİLİRLİK)","Diğer uygulamalarda ekranı okuma, dokunma, yazma, geri/ana ekran"],
 ["dosya","TÜM DOSYALARA ERİŞİM","Telefondaki dosyaları listeleme, okuma, yazma, taşıma"],
 ["bildirim","BİLDİRİMLERİ OKUMA","Gelen bildirimleri sesli okuyabilme"],
 ["ayar","SİSTEM AYARLARINI DEĞİŞTİRME","Ekran parlaklığı"],
 ["ustte","DİĞER UYGULAMALARIN ÜSTÜNDE","Arka plandayken uygulama açabilme"],
 ["rahatsiz","RAHATSIZ ETMEYİN ERİŞİMİ","Telefonu sessize alma"]];
function refreshYetki(){
  const el=$("#yList");if(!el||!hasNative)return;let st={};try{st=JSON.parse(Native.permStatus())}catch(e){}
  el.innerHTML="";
  YETKI.forEach(([k,ad,ac])=>{const d=document.createElement("div");d.className="btn";d.style.cssText="text-align:left;line-height:1.35;"+(st[k]?"border-color:#3dff9a;color:#3dff9a":"");
    d.innerHTML=`${st[k]?"✓":"○"} ${ad}<br><span style="font-size:11px;opacity:.75;letter-spacing:0">${ac}${k==="temel"&&st.eksik?" — eksik: "+st.eksik:""}</span>`;
    d.onclick=()=>{if(k==="temel")Native.requestAllPermissions();else Native.openGrant(k)};el.appendChild(d)});
}
function openYetki(){refreshYetki();openPanel("pYetki")}
$("#yClose").onclick=$("#yDone").onclick=()=>closePanel();
$("#yApp").onclick=()=>hasNative&&Native.openGrant("uygulama");
(function(){const b=document.createElement("div");b.className="btn";b.textContent="TELEFON YETKİLERİ";b.onclick=()=>{closePanel();openYetki()};$("#sKey").parentNode.insertBefore(b,$("#sKey"))})();

/* ---------- ilk kurulum: anahtar girilince izinler otomatik istenir ---------- */
const _startApp0=startApp;
startApp=function(){
  _startApp0();
  if(hasNative&&!store.get("kurulum81")){store.set("kurulum81","1");Native.requestAllPermissions();setTimeout(openYetki,900)}
};
