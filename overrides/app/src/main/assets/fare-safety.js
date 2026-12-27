/* FareScout comparison rules: same-currency totals only, strict nonstop evidence, no booking guarantees. */
(function(root,factory){
  const api=factory();
  if(typeof module==='object' && module.exports) module.exports=api; else root.FareScoutComparison=api;
})(typeof globalThis!=='undefined'?globalThis:this,function(){
  'use strict';
  function date(s) {
    if(typeof s!=='string'||!/^\d{4}-\d{2}-\d{2}$/.test(s))return false;
    const d=new Date(s+'T12:00:00Z');
    return !isNaN(d.getTime())&&d.toISOString().slice(0,10)===s;
  }
  function validate(q,today){
    if(!/^[A-Z]{3}$/.test(q.origin)||!/^[A-Z]{3}$/.test(q.destination)||q.origin===q.destination)throw Error('Choose two different 3-letter airport codes.');
    if(!['oneway','roundtrip'].includes(q.tripType)||!['economy','premium_economy','business','first'].includes(q.cabin))throw Error('Select a valid trip and cabin.');
    if(!Number.isInteger(q.adults)||q.adults<1||q.adults>9)throw Error('Choose 1–9 adults.');
    if(!date(q.departureDate)||q.departureDate<today)throw Error('Select a valid future or today departure.');
    if(q.tripType==='roundtrip'&&(!date(q.returnDate)||q.returnDate<q.departureDate))throw Error('Return date must not precede departure.');
    return q;
  }
  function compare(rows,q){
    const kept=(Array.isArray(rows)?rows:[]).filter(x=>{
      if(!x||typeof x.price!=='number'||!Number.isFinite(x.price)||x.price<=0||!(/^[A-Z]{3}$/).test(x.currency))return false;
      if(!Number.isInteger(x.stops)||x.stops<0||x.origin!==q.origin||x.destination!==q.destination)return false;
      if(typeof x.depart!=='string'||x.depart.slice(0,10)!==q.departureDate)return false;
      if(q.tripType==='roundtrip'&&(!Number.isInteger(x.returnStops)||x.returnStops<0||typeof x.returnDepart!=='string'||x.returnDepart.slice(0,10)!==q.returnDate))return false;
      return !q.directOnly||(x.stops===0&&(q.tripType!=='roundtrip'||x.returnStops===0));
    });
    return kept.sort((a,b)=>a.currency===b.currency?a.price-b.price:a.currency==='INR'?-1:b.currency==='INR'?1:a.currency.localeCompare(b.currency));
  }
  function searchUrl(q){
    const route='Flights from '+q.origin+' to '+q.destination+' on '+q.departureDate+(q.tripType==='roundtrip'?' returning '+q.returnDate:'')+' '+q.cabin.replace('_',' ')+' class '+q.adults+' adult(s)'+(q.directOnly?' nonstop':'');
    return 'https://www.google.com/travel/flights?q='+encodeURIComponent(route);
  }
  return Object.freeze({validate,compare,searchUrl,date});
});
