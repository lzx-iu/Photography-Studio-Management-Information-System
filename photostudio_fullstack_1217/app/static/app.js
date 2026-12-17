document.addEventListener('DOMContentLoaded',()=>{const q=document.getElementById('orderSearch'),f=document.getElementById('stageFilter'),rows=[...document.querySelectorAll('.order-row')],empty=document.getElementById('noOrders');function apply(){let n=0;rows.forEach(r=>{const ok=(!q||r.dataset.search.toLowerCase().includes(q.value.toLowerCase()))&&(!f||!f.value||r.dataset.stage===f.value);r.classList.toggle('d-none',!ok);if(ok)n++});if(empty)empty.classList.toggle('d-none',n!==0)}if(q)q.addEventListener('input',apply);if(f)f.addEventListener('change',apply);document.querySelectorAll('[data-confirm]').forEach(el=>el.addEventListener('click',e=>{if(!confirm(el.dataset.confirm))e.preventDefault()}));});
// Customer first-use walkthrough. It is dismissible; the completion state is stored server-side.
document.addEventListener('DOMContentLoaded',()=>{
  const guide=document.getElementById('customerGuide');
  if(guide && window.bootstrap){ new bootstrap.Modal(guide,{backdrop:'static',keyboard:true}).show(); }
});
