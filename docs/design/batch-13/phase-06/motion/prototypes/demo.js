/* shared: reduced-motion detection + manual override toggle */
window.RM = (function(){
  const mq = matchMedia('(prefers-reduced-motion: reduce)');
  let forced = false;
  const api = { get reduced(){ return forced || mq.matches; }, on(fn){ mq.addEventListener('change',fn); document.addEventListener('rm-change',fn); } };
  document.addEventListener('DOMContentLoaded',()=>{
    const bar=document.createElement('div'); bar.className='rm-toggle';
    bar.innerHTML='<label><input type="checkbox" id="rm-force"> Mô phỏng giảm chuyển động (prefers-reduced-motion)</label><span class="note" id="rm-state"></span>';
    document.body.prepend(bar);
    const cb=bar.querySelector('input'), st=bar.querySelector('#rm-state');
    const upd=()=>{document.documentElement.dataset.forceReduce=String(forced);st.textContent='Hệ điều hành: '+(mq.matches?'GIẢM':'bình thường')+' · hiệu lực: '+(api.reduced?'GIẢM':'đầy đủ');document.dispatchEvent(new Event('rm-change'))};
    cb.addEventListener('change',()=>{forced=cb.checked;upd()}); mq.addEventListener('change',upd); upd();
  });
  return api;
})();
