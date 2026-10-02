(()=>{
'use strict';
const $=id=>document.getElementById(id);
const CACHE_KEY='farescout_stay_recent_v670';
const RESULT_KEY='farescout_stay_last_result_v670';
const SINGAPORE_DEST_ID='-73635';
let allResults=[];
let lastMeta=null;
let deferredInstall=null;
let toastTimer=null;

const Native=window.FareScoutAndroid||null;
const nativePending=new Map();
window.FareScoutNative={resolve(id,payload){const p=nativePending.get(String(id));if(!p)return;nativePending.delete(String(id));clearTimeout(p.timer);p.resolve(payload||{});}};
function nativeCall(method,payload,timeout=15000){
  return new Promise((resolve,reject)=>{
    if(!Native||typeof Native[method]!=='function'){reject(new Error('Native Android bridge is unavailable.'));return;}
    const id='n'+Date.now().toString(36)+Math.random().toString(36).slice(2,8);
    const timer=setTimeout(()=>{nativePending.delete(id);reject(Object.assign(new Error('Live provider took too long.'),{name:'AbortError'}));},timeout);
    nativePending.set(id,{resolve,reject,timer});
    try{ if(payload===undefined||payload===null) Native[method](id); else Native[method](id,JSON.stringify(payload)); }
    catch(e){clearTimeout(timer);nativePending.delete(id);reject(e)}
  });
}
function parseNative(raw){try{return typeof raw==='string'?JSON.parse(raw):raw}catch{return {ok:false,message:'Invalid native response.'}}}


function esc(s=''){return String(s).replace(/[&<>'"]/g,c=>({'&':'&amp;','<':'&lt;','>':'&gt;',"'":'&#39;','"':'&quot;'}[c]));}
function ymd(d){const x=new Date(d);const y=x.getFullYear(),m=String(x.getMonth()+1).padStart(2,'0'),day=String(x.getDate()).padStart(2,'0');return `${y}-${m}-${day}`;}
function addDays(s,n){const d=new Date(`${s}T12:00:00`);d.setDate(d.getDate()+Number(n));return ymd(d);}
function nights(a,b){if(!a||!b)return 0;return Math.round((new Date(`${b}T12:00:00`)-new Date(`${a}T12:00:00`))/86400000);}
function money(v,c='INR'){const n=Number(v);if(!Number.isFinite(n))return '—';try{return new Intl.NumberFormat('en-IN',{style:'currency',currency:c,maximumFractionDigits:0}).format(n)}catch{return `${c} ${Math.round(n).toLocaleString('en-IN')}`}}
function toast(msg){const el=$('toast');el.textContent=msg;el.classList.add('show');clearTimeout(toastTimer);toastTimer=setTimeout(()=>el.classList.remove('show'),2300)}
function querySig(){return [$('destination').value.trim().toLowerCase(),$('checkin').value,$('checkout').value,$('adults').value,$('scanDepth').value].join('|')}
function resultSig(meta){return [String(meta?.destination||'').toLowerCase(),meta?.checkin||'',meta?.checkout||'',meta?.adults||''].join('|')}

function setDates(){
  const today=new Date();today.setHours(12,0,0,0);const ci=new Date(today);ci.setDate(ci.getDate()+14);const co=new Date(ci);co.setDate(co.getDate()+8);
  $('checkin').min=ymd(today);$('checkout').min=ymd(today);$('checkin').value=ymd(ci);$('checkout').value=ymd(co);
}
function syncCheckoutMin(){
  const ci=$('checkin').value;if(!ci)return;$('checkout').min=addDays(ci,1);if(!$('checkout').value||nights(ci,$('checkout').value)<1)$('checkout').value=addDays(ci,7);
  syncDurationChips();buildLinks();updateSearchHint();
}
function syncDurationChips(){const n=nights($('checkin').value,$('checkout').value);document.querySelectorAll('[data-nights]').forEach(b=>b.classList.toggle('active',Number(b.dataset.nights)===n));}
function updateSearchHint(){const n=nights($('checkin').value,$('checkout').value);$('searchHint').textContent=`${$('scanDepth').value} stays · ${Math.max(0,n)} nights · Singapore`;}
function providerUrls(){
  const dest=$('destination').value.trim()||'Singapore',ci=$('checkin').value,co=$('checkout').value,a=$('adults').value||'2',ng=Math.max(1,nights(ci,co));
  return {
    booking:`https://www.booking.com/searchresults.html?ss=${encodeURIComponent(dest)}&dest_id=${/^singapore$/i.test(dest)?SINGAPORE_DEST_ID:''}&dest_type=city&checkin=${ci}&checkout=${co}&group_adults=${a}&group_children=0&no_rooms=1&selected_currency=INR&lang=en-us&order=price`,
    hostelworld:`https://www.hostelworld.com/search?search_keywords=${encodeURIComponent(dest)}&country=Singapore&city=Singapore&date_from=${ci}&date_to=${co}&number_of_guests=${a}`,
    agoda:`https://www.agoda.com/search?city=4064&checkIn=${ci}&los=${ng}&rooms=1&adults=${a}&currency=INR&sort=priceLowToHigh`,
    google:`https://www.google.com/travel/hotels?q=${encodeURIComponent(dest+' hotels')}&checkin=${ci}&checkout=${co}&curr=INR&hl=en`
  };
}
function buildLinks(){const u=providerUrls();Object.entries(u).forEach(([k,v])=>{const el=$(k);if(el)el.href=v;});}

function openSheet(id){$('sheetBackdrop').classList.remove('hidden');const el=$(id);el.classList.add('open');el.setAttribute('aria-hidden','false');document.body.style.overflow='hidden'}
function closeSheets(){$('sheetBackdrop').classList.add('hidden');['settingsSheet','filterSheet'].forEach(id=>{const el=$(id);el.classList.remove('open');el.setAttribute('aria-hidden','true')});document.body.style.overflow=''}

async function apiStatus(network=false){
  try{
    let j;
    if(Native){j=network?await nativeCall('testConnection',null,9000):parseNative(Native.getStatus());}
    else throw new Error('Android bridge unavailable');
    const dot=$('statusDot');dot.className='status-dot'+(j.configured?(j.live===false?' error':' live'):'');
    $('apiStatusText').textContent=j.configured?(j.live===false?'Key configured · connection issue':j.live===true?'StayAPI connected':'API key configured'):'Add StayAPI key';
    let usage=j.message||'';if(j.remaining!=null)usage=`${j.remaining} requests remaining`;
    $('apiUsageText').textContent=usage||'Live key stays encrypted on this phone.';
    $('heroStatus').textContent=j.configured?(j.live===false?'Check API':'Connected'):'Add key';
    return j;
  }catch(e){$('apiStatusText').textContent='Android bridge unavailable';$('statusDot').className='status-dot error';$('heroStatus').textContent='Offline';return null}
}
async function saveKey(){
  const key=$('apiKey').value.trim();if(!key){setSettingsMsg('Paste a StayAPI key first.','error');return}
  $('saveKey').disabled=true;setSettingsMsg('Encrypting and saving on this phone…');
  try{
    if(!Native)throw new Error('Android bridge unavailable');
    const j=parseNative(Native.saveApiKey(key));if(!j.ok)throw new Error(j.error||j.message||'Could not save API key');
    $('apiKey').value='';setSettingsMsg('API key saved. Testing connection…','ok');const status=await apiStatus(true);if(status?.live)setSettingsMsg('Connected. Live stay search is ready.','ok');else setSettingsMsg(status?.message||'Key saved; live connection could not be confirmed.','error');
  }catch(e){setSettingsMsg(e.message||'Could not save API key.','error')}finally{$('saveKey').disabled=false}
}
function setSettingsMsg(msg,type=''){$('settingsMessage').textContent=msg;$('settingsMessage').className=`settings-message ${type}`.trim()}

function loadRecent(){try{return JSON.parse(localStorage.getItem(CACHE_KEY)||'[]')}catch{return []}}
function saveRecent(meta){
  const item={destination:meta.destination||$('destination').value,checkin:meta.checkin||$('checkin').value,checkout:meta.checkout||$('checkout').value,adults:meta.adults||Number($('adults').value),rows:Number($('scanDepth').value),count:(meta.results||allResults).length,best:(meta.best||allResults[0])?.totalPrice||null,currency:(meta.best||allResults[0])?.currency||'INR',at:Date.now()};
  const list=loadRecent().filter(x=>![x.destination,x.checkin,x.checkout,x.adults].join('|').includes('undefined')).filter(x=>[x.destination,x.checkin,x.checkout,x.adults].join('|')!==[item.destination,item.checkin,item.checkout,item.adults].join('|'));
  list.unshift(item);localStorage.setItem(CACHE_KEY,JSON.stringify(list.slice(0,6)));renderRecent();
}
function renderRecent(){
  const list=loadRecent();$('cacheStat').textContent=String(list.length);const root=$('recentList');
  if(!list.length){root.innerHTML='<div class="empty-state soft-inset"><strong>No recent searches yet.</strong><span>Your last Singapore searches will appear here.</span></div>';return}
  root.innerHTML=list.map((x,i)=>`<button class="recent-item" data-recent="${i}" type="button"><span>↻</span><div><b>${esc(x.destination)}</b><small>${esc(x.checkin)} → ${esc(x.checkout)} · ${x.adults} guest${x.adults===1?'':'s'}${x.best?` · from ${money(x.best,x.currency)}`:''}</small></div><i>→</i></button>`).join('');
  root.querySelectorAll('[data-recent]').forEach(b=>b.onclick=()=>{const x=list[Number(b.dataset.recent)];$('destination').value=x.destination;$('checkin').value=x.checkin;$('checkout').value=x.checkout;$('adults').value=String(x.adults);$('scanDepth').value=String(x.rows||25);syncCheckoutMin();document.getElementById('searchCard').scrollIntoView({behavior:'smooth',block:'start'});search();});
}
function storeLast(meta){try{localStorage.setItem(RESULT_KEY,JSON.stringify({at:Date.now(),meta,results:allResults.slice(0,60)}))}catch{}}
function restoreLast(){
  try{const x=JSON.parse(localStorage.getItem(RESULT_KEY)||'null');if(!x||Date.now()-x.at>30*60*1000||!Array.isArray(x.results)||!x.results.length)return false;allResults=x.results;lastMeta={...x.meta,cached:true,browserCache:true};renderSummary(lastMeta);renderResults();$('filterBtn').classList.remove('hidden');$('resultMeta').textContent='Instantly restored from this phone · refresh search for live prices';return true}catch{return false}
}

function filtered(){
  let arr=[...allResults];const t=$('type').value,c=$('cancel').value,s=$('sort').value;
  if(t!=='all')arr=arr.filter(x=>x.category===t);if(c==='free')arr=arr.filter(x=>x.freeCancellation);
  arr.sort((a,b)=>s==='nightly'?a.nightlyPrice-b.nightlyPrice:s==='rating'?(b.reviewScore||0)-(a.reviewScore||0):s==='distance'?(a.distanceKm??999)-(b.distanceKm??999):a.totalPrice-b.totalPrice);
  return arr;
}
function renderSummary(meta={}){
  if(!allResults.length){$('summary').classList.add('hidden');return}const best=[...allResults].sort((a,b)=>a.totalPrice-b.totalPrice)[0],night=[...allResults].sort((a,b)=>a.nightlyPrice-b.nightlyPrice)[0];
  $('summary').classList.remove('hidden');$('summary').innerHTML=`<div class="summary-card"><small>Cheapest total</small><strong>${money(best.totalPrice,best.currency)}</strong><span>${esc(best.name)} · ${best.nights} nights</span></div><div class="summary-card"><small>Lowest nightly</small><strong>${money(night.nightlyPrice,night.currency)}</strong><span>${money(night.nightlyPrice,night.currency)}/night</span></div><div class="summary-card"><small>Search</small><strong>${allResults.length}</strong><span>${meta.cached?'cached':'live'}${meta.stale?' · recent fallback':''}</span></div>`;
}
function stayCard(x,i){
  const img=x.imageUrl?`<img src="${esc(x.imageUrl)}" alt="" loading="lazy" referrerpolicy="no-referrer" onerror="this.remove()">`:'';
  const addr=x.address||'Singapore';const facts=[];if(x.freeCancellation)facts.push('Free cancellation');if(x.noPrepayment)facts.push('No prepay');if(Number.isFinite(x.distanceKm))facts.push(`${x.distanceKm.toFixed(1)} km centre`);if(x.unitLabel)facts.push(x.unitLabel);
  const url=x.url||$('booking').href;
  return `<article class="stay-card"><div class="stay-photo">${img}<span class="rank">#${i+1}</span></div><div class="stay-body"><div class="stay-title-row"><h3>${esc(x.name)}</h3><span class="type-badge">${x.category==='hostel'?'HOSTEL':'STAY'}</span></div><div class="stay-meta">${esc(addr)}</div><div class="price-line"><div><strong>${money(x.totalPrice,x.currency)}</strong><small>${money(x.nightlyPrice,x.currency)}/night · ${x.nights} nights</small></div><div class="rating">${x.reviewScore?`★ ${x.reviewScore}`:'No score'}</div></div><div class="stay-facts">${facts.slice(0,3).map(f=>`<span class="fact">${esc(f)}</span>`).join('')}</div><div class="stay-actions"><a href="${esc(url)}" target="_blank" rel="noopener">View stay ↗</a><button type="button" data-copy="${esc(x.name)}">Copy</button></div></div></article>`;
}
function renderResults(){
  const arr=filtered();const root=$('results');if(!arr.length){root.innerHTML='<div class="empty-state soft-inset"><div class="empty-icon">⌕</div><strong>No matches for these filters.</strong><span>Change the filters or search again.</span></div>';return}
  root.innerHTML=arr.map(stayCard).join('');root.querySelectorAll('[data-copy]').forEach(b=>b.onclick=async()=>{try{await navigator.clipboard.writeText(b.dataset.copy);toast('Stay name copied')}catch{toast('Copy not available')}});
}
function showLoading(cachedShown=false){if(cachedShown)return;$('results').innerHTML='<div class="loading-state soft-inset"><div class="loader"></div><strong>Checking live Singapore prices…</strong><span>Fast mode uses one compact provider request. Direct comparison links above are already ready.</span></div>'}

async function search(){
  buildLinks();const ci=$('checkin').value,co=$('checkout').value;if(!ci||!co||nights(ci,co)<1){toast('Check-out must be after check-in');return}
  const button=$('searchBtn'),old=button.innerHTML;button.disabled=true;button.querySelector('b').textContent='Searching live prices…';$('resultMeta').textContent='Checking live prices…';
  let cachedShown=false;try{const local=JSON.parse(localStorage.getItem(RESULT_KEY)||'null');const wanted=[$('destination').value.trim().toLowerCase(),ci,co,$('adults').value].join('|');if(local?.meta&&resultSig(local.meta)===wanted&&Date.now()-local.at<30*60*1000&&local.results?.length){allResults=local.results;lastMeta={...local.meta,browserCache:true,cached:true};renderSummary(lastMeta);renderResults();cachedShown=true;$('filterBtn').classList.remove('hidden');$('resultMeta').textContent='Instant cached results shown · refreshing live…'}}catch{}
  showLoading(cachedShown);
  const tm=setTimeout(()=>{},0);
  try{
    const body={destination:$('destination').value.trim()||'Singapore',checkin:ci,checkout:co,adults:Number($('adults').value),rows:Number($('scanDepth').value),currency:'INR'};
    const j=await nativeCall('searchStays',body,14000);if(!j||!j.ok)throw new Error(j?.error||j?.message||'Live stay search failed');
    allResults=Array.isArray(j.results)?j.results:[];lastMeta=j;$('filterBtn').classList.toggle('hidden',!allResults.length);if(!allResults.length){$('summary').classList.add('hidden');$('results').innerHTML='<div class="empty-state soft-inset"><div class="empty-icon">⌕</div><strong>No priced stays returned.</strong><span>Use Booking.com, Hostelworld, Agoda or Google Hotels above for the same dates.</span></div>';$('resultMeta').textContent='No live priced rows returned · direct comparison links are ready';return}
    renderSummary(j);renderResults();storeLast(j);saveRecent({...j,results:allResults});$('resultMeta').textContent=`${j.destination} · ${j.nights} nights · ${allResults.length} priced stays · ${j.cached?(j.stale?'recent fallback':'server cache'):'fresh live'}`;$('heroStatus').textContent=j.cached?'Cached':'Live';if(j.warning)toast(j.warning);else toast(j.cached?'Fast cached prices loaded':'Live prices loaded');
  }catch(e){
    if(e.name==='AbortError'){if(cachedShown){$('resultMeta').textContent='Live refresh timed out · showing recent phone cache';toast('Live refresh took too long; recent results kept')}else{$('results').innerHTML='<div class="empty-state soft-inset"><div class="empty-icon">↗</div><strong>Live API took too long.</strong><span>Use the instant provider links above, or try Fast · 25 stays again.</span></div>';$('resultMeta').textContent='Live request timed out after 10 seconds'}}
    else if(!cachedShown){$('summary').classList.add('hidden');$('results').innerHTML=`<div class="empty-state soft-inset"><div class="empty-icon">⚙</div><strong>Live search is not connected.</strong><span>${esc(e.message||'Search failed')} Open Settings to add/test the API key. Direct provider links still work.</span></div>`;$('resultMeta').textContent='Direct comparison links remain available';openSheet('settingsSheet')}
  }finally{clearTimeout(tm);button.disabled=false;button.innerHTML=old;updateSearchHint()}
}

function setupInstall(){$('installBtn').classList.add('hidden')}
function bind(){
  if($('flightsInfo'))$('flightsInfo').onclick=()=>{location.href='flights.html'};
  ['booking','hostelworld','agoda','google'].forEach(id=>{const a=$(id);if(a&&Native)a.addEventListener('click',e=>{e.preventDefault();Native.openUrl(a.href)})});
  $('openSettings').onclick=$('bottomSettings').onclick=()=>openSheet('settingsSheet');$('closeSettings').onclick=closeSheets;$('sheetBackdrop').onclick=closeSheets;$('filterBtn').onclick=()=>openSheet('filterSheet');$('closeFilters').onclick=closeSheets;
  $('saveKey').onclick=saveKey;$('testApi').onclick=async()=>{setSettingsMsg('Testing live connection…');const j=await apiStatus(true);setSettingsMsg(j?.live?'Connection successful.':j?.message||'Connection failed.',j?.live?'ok':'error')};$('toggleKey').onclick=()=>{const i=$('apiKey');i.type=i.type==='password'?'text':'password';$('toggleKey').textContent=i.type==='password'?'Show':'Hide'};
  $('searchBtn').onclick=search;$('bottomSearch').onclick=()=>{$('searchCard').scrollIntoView({behavior:'smooth',block:'start'});setTimeout(search,250)};$('refreshLinks').onclick=()=>{buildLinks();toast('Comparison links refreshed')};$('clearDest').onclick=()=>{$('destination').value='';$('destination').focus();buildLinks()};
  $('checkin').onchange=syncCheckoutMin;$('checkout').onchange=()=>{syncDurationChips();buildLinks();updateSearchHint()};$('destination').oninput=buildLinks;$('adults').onchange=()=>{buildLinks();updateSearchHint()};$('scanDepth').onchange=updateSearchHint;
  document.querySelectorAll('[data-nights]').forEach(b=>b.onclick=()=>{if(!$('checkin').value)return;$('checkout').value=addDays($('checkin').value,Number(b.dataset.nights));syncCheckoutMin()});
  document.querySelectorAll('[data-area]').forEach(b=>b.onclick=()=>{$('destination').value=b.dataset.area;document.querySelectorAll('[data-area]').forEach(x=>x.classList.remove('active'));b.classList.add('active');buildLinks()});
  ['sort','type','cancel'].forEach(id=>$(id).onchange=()=>{renderResults();closeSheets()});$('clearRecent').onclick=()=>{localStorage.removeItem(CACHE_KEY);renderRecent();toast('Recent searches cleared')};
}
function init(){setDates();syncCheckoutMin();buildLinks();bind();renderRecent();restoreLast();apiStatus(false);setupInstall();document.querySelector('[data-area="Singapore"]').classList.add('active')}
document.addEventListener('DOMContentLoaded',init);
})();