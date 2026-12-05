'use strict';

const employeeSearchPage={title:'جست‌وجوی کارکنان',description:'معیارهای موردنیاز شغل یا تخصص را انتخاب کنید و پروندهٔ افراد مطابق با آن‌ها را بررسی کنید.'};
const employeeSearchState={filters:{},response:null,busy:false,requestId:0,filtersExpanded:true,hasSearched:false,textQuery:'',textError:''};

function employeeSearchFields(){return [
  {name:'specialityId',label:'تخصص',ref:'specialities'},
  {name:'organizationalLevelId',label:'سطح سازمانی موردنیاز',ref:'organizational-levels'},
  {name:'gender',label:'جنسیت',choices:employeeGenders},
  {name:'ageMin',label:'حداقل سن',type:'integer',min:0,max:150},
  {name:'ageMax',label:'حداکثر سن',type:'integer',min:0,max:150},
  {name:'experienceMin',label:'حداقل سابقه',type:'decimal',min:0,max:300},
  {name:'experienceMax',label:'حداکثر سابقه',type:'decimal',min:0,max:300},
  {name:'marineExperienceMin',label:'حداقل سابقه دریایی (سال)',type:'decimal',min:0,max:100},
  {name:'marineExperienceMax',label:'حداکثر سابقه دریایی (سال)',type:'decimal',min:0,max:100},
  {name:'educationLevel',label:'مقطع تحصیلی',choices:educationLevels},
  {name:'degree',label:'مدرک تحصیلی / رشته',type:'text'},
  {name:'assessmentScoreMin',label:'حداقل برآورد موفقیت',type:'decimal',min:0},
  {name:'assessmentScoreMax',label:'حداکثر برآورد موفقیت',type:'decimal',min:0}
];}

function invalidateEmployeeSearch(){
  employeeSearchState.requestId++;employeeSearchState.response=null;employeeSearchState.busy=false;
  employeeSearchState.filtersExpanded=true;employeeSearchState.hasSearched=false;
}

function updateEmployeeSearchFilters(){
  const body=$('candidate-filter-body'),toggle=$('candidate-filter-toggle');
  if(!body||!toggle)return;
  const expanded=employeeSearchState.filtersExpanded;
  $('candidate-filter-header').hidden=!employeeSearchState.hasSearched;
  $('employee-search-form').classList.toggle('filters-collapsed',!expanded);
  body.inert=!expanded;
  body.setAttribute('aria-hidden',String(!expanded));
  toggle.setAttribute('aria-expanded',String(expanded));
  toggle.disabled=employeeSearchState.busy;
  $('candidate-text-controls').disabled=employeeSearchState.busy;
  updateEmployeeTextSummary();
  $('candidate-filter-toggle-label').textContent=expanded?'بستن فیلترها':'تغییر فیلترها';
  const count=Object.values(employeeSearchState.filters).filter(value=>String(value??'').trim()).length;
  $('candidate-filter-summary').textContent=count?`${number(count)} معیار انتخاب‌شده`:'بدون محدودیت؛ همهٔ کارکنان';
}

function updateEmployeeTextSummary(){
  const panel=$('candidate-text-summary');if(!panel)return;
  const summary=employeeSearchFields().flatMap(field=>{
    const value=employeeSearchState.filters[field.name];if(value==null||String(value).trim()==='')return [];
    const shown=field.ref?referenceRows(field.ref).find(row=>String(row.id)===String(value))?.title||value
      :field.choices?field.choices[value]||value
      :['integer','decimal'].includes(field.type)?String(value).replace(/[0-9]/g,d=>'۰۱۲۳۴۵۶۷۸۹'[d]):value;
    return [`${field.label}: ${shown}`];
  });
  panel.hidden=!summary.length;
  panel.textContent='معیارهای فعلی: '+summary.join(' · ');
}

function searchEmployeesFromText(){
  if(employeeSearchState.busy||!can('employee-search'))return;
  employeeSearchState.textQuery=$('candidate-text-query').value;
  try{
    const filters=employeeTextSearch.parse(employeeSearchState.textQuery,{
      specialities:referenceRows('specialities'),organizationalLevels:referenceRows('organizational-levels')
    });
    employeeSearchState.filters=filters;employeeSearchState.textError='';employeeSearchState.response=null;
    renderEmployeeSearch();
    searchEmployees();
  }catch(error){
    employeeSearchState.textError=error.message;employeeSearchState.response=null;
    $('candidate-text-error').textContent=error.message;$('candidate-text-error').hidden=false;
    $('candidate-text-query').setAttribute('aria-invalid','true');
    setEmployeeSearchFiltersExpanded(true);renderEmployeeSearchResults();$('candidate-text-query').focus();
  }
}

function setEmployeeSearchFiltersExpanded(expanded){
  employeeSearchState.filtersExpanded=expanded;
  updateEmployeeSearchFilters();
}

function focusEmployeeSearchResults(){
  const heading=$('candidate-results-title');
  if(!heading)return;
  heading.focus({preventScroll:true});
  const form=$('employee-search-form');
  if(form.getBoundingClientRect().top<0){
    form.scrollIntoView({block:'start',behavior:matchMedia('(prefers-reduced-motion: reduce)').matches?'instant':'smooth'});
  }
}

function renderEmployeeSearch(){
  const fields=employeeSearchFields(),filters=employeeSearchState.filters;
  const control=name=>{
    const f=fields.find(field=>field.name===name),value=filters[name]??'';
    const attrs=`id="candidate-${name}" name="${name}" aria-describedby="candidate-error-${name}"`;
    let input;
    if(f.ref||f.choices){
      const choices=f.ref?referenceRows(f.ref).map(row=>[String(row.id),`${row.title}${f.ref==='organizational-levels'?` — ${row.level==null?'عدد سطح تعیین نشده':`سطح ${number(row.level)}`}`:''}`]):Object.entries(f.choices);
      input=`<select ${attrs}><option value="">همه</option>${choices.map(([id,title])=>`<option value="${escapeHtml(id)}" ${String(value)===id?'selected':''}>${escapeHtml(title)}</option>`).join('')}</select>`;
    }else input=`<input ${attrs} type="text" ${f.type==='text'?'maxlength="200" placeholder="مثلاً مهندسی دریا"':`inputmode="${f.type==='integer'?'numeric':'decimal'}" dir="ltr" maxlength="${name.startsWith('assessmentScore')?103:12}" placeholder="بدون محدودیت"`} value="${escapeHtml(value)}">`;
    return `<div class="field"><label for="candidate-${name}">${f.label}</label>${input}<span class="field-error" id="candidate-error-${name}"></span></div>`;
  };
  const range=(title,first,last,hint)=>`<fieldset class="candidate-filter"><legend>${title}</legend><div class="candidate-range">${control(first)}${control(last)}</div><p class="field-help">${hint}</p></fieldset>`;
  $('page-content').innerHTML=`<form id="employee-search-form" class="data-panel candidate-search-form">
    <fieldset id="candidate-text-controls" class="candidate-text-controls">
      <div class="field"><label for="candidate-text-query">جست‌وجوی متنی</label>
        <div class="candidate-text-row"><input id="candidate-text-query" type="text" maxlength="500" value="${escapeHtml(employeeSearchState.textQuery)}" aria-describedby="candidate-text-help candidate-text-error" ${employeeSearchState.textError?'aria-invalid="true"':''} placeholder="مثلاً: سن بیش از ۴۰ سال و دارای سابقه دریایی با جنسیت مرد"><button type="submit" class="button primary" id="candidate-text-submit">${icon('search')}جست‌وجو با متن</button></div>
      </div>
      <p id="candidate-text-help" class="field-help">معیارهای متن جایگزین فیلترهای قبلی می‌شوند و می‌توانید آن‌ها را در فرم اصلاح کنید. برای اعداد از «حداقل»، «حداکثر»، «بیش از»، «کمتر از» یا «بین … و …» استفاده کنید.</p>
      <div id="candidate-text-error" class="alert error" role="alert" ${employeeSearchState.textError?'':'hidden'}>${escapeHtml(employeeSearchState.textError)}</div>
      <p id="candidate-text-summary" class="candidate-text-summary" hidden></p>
    </fieldset>
    <div id="candidate-filter-header" class="candidate-filter-header" hidden>
      <div><h2>فیلترهای جست‌وجو</h2><p id="candidate-filter-summary"></p></div>
      <button type="button" id="candidate-filter-toggle" class="button secondary" aria-expanded="true" aria-controls="candidate-filter-body"><span id="candidate-filter-toggle-label">بستن فیلترها</span><svg class="candidate-filter-chevron" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" aria-hidden="true"><path d="m6 9 6 6 6-6"/></svg></button>
    </div>
    <div id="candidate-filter-body" class="candidate-filter-body"><div class="candidate-filter-inner">
    <p class="candidate-intro">همهٔ فیلترها اختیاری‌اند و هم‌زمان اعمال می‌شوند. با خالی گذاشتن فیلترها، همهٔ کارکنان نمایش داده می‌شوند.</p>
    <div id="candidate-error" class="alert error" role="alert" hidden></div>
    <fieldset id="candidate-controls" class="candidate-controls" ${employeeSearchState.busy?'disabled':''}>
      <div class="candidate-filter-grid">
        <fieldset class="candidate-filter"><legend>تخصص و سطح سازمانی</legend>${control('specialityId')}${control('organizationalLevelId')}<p class="field-help">هم‌تراز یا یک رده پایین‌تر؛ مثلاً برای سطح ۳، سطوح ۳ و ۲ بررسی می‌شوند.</p></fieldset>
        ${range('بازهٔ سن','ageMin','ageMax','سال کامل، بر اساس تاریخ تولد تا امروز؛ دو سر بازه محاسبه می‌شوند.')}
        ${range('بازهٔ سابقهٔ محاسبه‌شده','experienceMin','experienceMax','سال کامل از شروع به کار + ۱٫۵ × سابقهٔ دریایی. برای محاسبه، هر دو مقدار باید ثبت شده باشند.')}
        <fieldset class="candidate-filter"><legend>اطلاعات فردی و دریایی</legend>${control('gender')}<div class="candidate-range candidate-marine-range">${control('marineExperienceMin')}${control('marineExperienceMax')}</div></fieldset>
        <fieldset class="candidate-filter"><legend>تحصیلات</legend>${control('educationLevel')}${control('degree')}<p class="field-help">رشته در مقطع انتخاب‌شده جست‌وجو می‌شود؛ بدون انتخاب مقطع، همهٔ رشته‌های ثبت‌شده بررسی می‌شوند.</p></fieldset>
        ${range('بازهٔ برآورد موفقیت','assessmentScoreMin','assessmentScoreMax','همان نمرهٔ ارزیابی محاسبه‌شده است؛ سقف ۱۰۰ ندارد.')}
      </div>
      <div class="candidate-actions"><button type="submit" class="button primary" id="candidate-submit">${icon('search')}جست‌وجو</button><button type="button" class="button secondary" id="candidate-reset">پاک کردن فیلترها</button></div>
    </fieldset>
    </div></div>
  </form><section id="candidate-results" class="candidate-results" aria-label="نتایج جست‌وجوی کارکنان" aria-live="polite"></section>`;
  $('candidate-filter-toggle').onclick=()=>setEmployeeSearchFiltersExpanded(!employeeSearchState.filtersExpanded);
  updateEmployeeSearchFilters();
  $('employee-search-form').addEventListener('submit',event=>{
    event.preventDefault();
    if(event.submitter?.id==='candidate-text-submit'||document.activeElement?.id==='candidate-text-query')searchEmployeesFromText();
    else searchEmployees();
  });
  $('candidate-text-query').addEventListener('input',event=>{
    employeeSearchState.textQuery=event.target.value;employeeSearchState.textError='';employeeSearchState.response=null;
    $('candidate-text-error').hidden=true;event.target.removeAttribute('aria-invalid');renderEmployeeSearchResults();
  });
  $('candidate-controls').addEventListener('keydown',event=>{
    if(event.key==='Enter'&&event.target.tagName==='INPUT'){event.preventDefault();searchEmployees();}
  });
  $('candidate-controls').addEventListener('input',()=>{
    for(const field of fields)employeeSearchState.filters[field.name]=$(`candidate-${field.name}`).value;
    employeeSearchState.response=null;updateEmployeeSearchFilters();renderEmployeeSearchResults();
  });
  $('candidate-reset').onclick=()=>{employeeSearchState.filters={};employeeSearchState.textQuery='';employeeSearchState.textError='';invalidateEmployeeSearch();renderEmployeeSearch();$('candidate-specialityId').focus();};
  renderEmployeeSearchResults();
}

function candidateFieldError(name,message){
  const input=$(`candidate-${name}`);if(!input)return;
  input.setAttribute('aria-invalid','true');$(`candidate-error-${name}`).textContent=message;
}

async function searchEmployees(page=1){
  if(employeeSearchState.busy||!can('employee-search'))return;
  $('candidate-error').hidden=true;employeeSearchState.textError='';$('candidate-text-error').hidden=true;
  $('employee-search-form').querySelectorAll('[aria-invalid]').forEach(input=>input.removeAttribute('aria-invalid'));
  $('employee-search-form').querySelectorAll('.field-error').forEach(error=>error.textContent='');
  const parameters=new URLSearchParams();let invalid=false;
  for(const field of employeeSearchFields()){
    const raw=$(`candidate-${field.name}`).value.trim();employeeSearchState.filters[field.name]=raw;
    if(!raw)continue;
    let value=raw;
    if(['integer','decimal'].includes(field.type)){
      value=normalizeDigits(raw);const n=Number(value);
      const valid=field.type==='integer'?/^\d+$/.test(value):/^\d+(\.\d{1,2})?$/.test(value);
      if(!valid||!Number.isFinite(n)||n<field.min||(field.max!=null&&n>field.max)){
        candidateFieldError(field.name,field.type==='integer'?'عدد صحیح بین ۰ تا ۱۵۰ وارد کنید.':field.max!=null?`عدد بین ۰ تا ${number(field.max)} با حداکثر دو رقم اعشار وارد کنید.`:'عدد صفر یا بزرگ‌تر با حداکثر دو رقم اعشار وارد کنید.');invalid=true;
      }
    }
    parameters.set(field.name,value);
  }
  for(const prefix of ['age','experience','marineExperience','assessmentScore']){
    const min=parameters.get(prefix+'Min'),max=parameters.get(prefix+'Max');
    if(min!=null&&max!=null&&Number(min)>Number(max)){
      candidateFieldError(prefix+'Max','حداکثر نباید از حداقل کمتر باشد.');invalid=true;
    }
  }
  if(invalid){setEmployeeSearchFiltersExpanded(true);employeeSearchState.response=null;renderEmployeeSearchResults();$('employee-search-form').querySelector('[aria-invalid]')?.focus();return;}
  parameters.set('page',page);parameters.set('pageSize','20');
  const requestId=++employeeSearchState.requestId;
  employeeSearchState.busy=true;employeeSearchState.response=null;$('candidate-controls').disabled=true;updateEmployeeSearchFilters();renderEmployeeSearchResults();
  try{
    const response=await api(`employees/search?${parameters}`);
    if(requestId!==employeeSearchState.requestId)return;
    employeeSearchState.response=response;employeeSearchState.hasSearched=true;employeeSearchState.filtersExpanded=false;
  }catch(error){
    if(requestId!==employeeSearchState.requestId)return;
    employeeSearchState.filtersExpanded=true;
    if(state.section==='employee-search'){
      updateEmployeeSearchFilters();
      $('candidate-error').textContent=error.message;$('candidate-error').hidden=false;
      for(const [name,message] of Object.entries(error.fields||{}))candidateFieldError(name,message);
    }
  }finally{
    if(requestId===employeeSearchState.requestId){
      employeeSearchState.busy=false;
      if(state.section==='employee-search'){
        $('candidate-controls').disabled=false;renderEmployeeSearchResults();updateEmployeeSearchFilters();
        if(employeeSearchState.response)focusEmployeeSearchResults();
        else{
          const error=$('employee-search-form').querySelector('[aria-invalid]')||$('candidate-error');
          if(error.id==='candidate-error')error.setAttribute('tabindex','-1');
          error.focus();
        }
      }
    }
  }
}

function renderEmployeeSearchResults(){
  const panel=$('candidate-results');if(!panel)return;
  if(employeeSearchState.busy){panel.innerHTML='<div class="loading" role="status">در حال جست‌وجو…</div>';return;}
  const result=employeeSearchState.response;
  if(!result){panel.innerHTML='<div class="candidate-prompt">معیارها را تعیین کنید و دکمهٔ «جست‌وجو» را بزنید.</div>';return;}
  const summary=`<div class="section-heading candidate-results-heading"><div class="candidate-results-title"><h2 id="candidate-results-title" tabindex="-1">نتایج جست‌وجو</h2><span class="candidate-result-count" role="status">${number(result.total)} نفر</span></div><span>محاسبه تا ${jalaliDate(result.asOfDate)}</span></div>`;
  if(!result.rows.length){panel.innerHTML=summary+'<div class="data-panel empty-state"><h3>فردی مطابق این معیارها پیدا نشد</h3><p>فیلترها یا بازه‌ها را تغییر دهید. اطلاعات خالی با شرط‌های انتخاب‌شده تطبیق داده نمی‌شوند.</p></div>';return;}
  const pages=Math.max(1,Math.ceil(result.total/result.pageSize));
  const columns=[['personnelCode','کد پرسنلی'],['fullName','نام و نام خانوادگی'],['specialityId','تخصص','specialities'],['grade','سطح سازمانی','organizational-levels'],['age','سن (سال)'],['experienceYears','سابقهٔ محاسبه‌شده (سال)'],['gender','جنسیت'],['marineExperience','سابقه دریایی'],['educationLevel','مقطع تحصیلی'],['degrees','مدرک تحصیلی / رشته'],['assessmentScore','برآورد موفقیت']];
  const value=(column,row)=>{
    const key=column[0];
    if(['age','experienceYears'].includes(key))return row[key]==null?'—':number(row[key]);
    if(key==='degrees')return `<span class="candidate-degree">${['bachelorMajor','masterMajor','doctoralMajor'].filter(name=>row[name]).map(name=>`${{bachelorMajor:'کارشناسی',masterMajor:'ارشد',doctoralMajor:'دکتری'}[name]}: ${escapeHtml(row[name])}`).join('<br>')||'—'}</span>`;
    return cell(sections.employees,column,row);
  };
  panel.innerHTML=summary+`<div class="data-panel"><div class="table-wrap candidate-results-table" tabindex="0" role="region" aria-label="جدول نتیجه‌ها"><table><thead><tr>${columns.map(column=>`<th scope="col">${column[1]}</th>`).join('')}<th scope="col">پرونده</th></tr></thead><tbody>${result.rows.map(row=>`<tr>${columns.map(column=>`<td>${value(column,row)}</td>`).join('')}<td><button type="button" class="text-button" data-candidate-profile="${row.id}">مشاهدهٔ پرونده</button></td></tr>`).join('')}</tbody></table></div><div class="pagination"><span>صفحهٔ ${number(result.page)} از ${number(pages)}</span><div class="pagination-buttons"><button type="button" class="button secondary" id="candidate-prev" ${result.page<=1?'disabled':''}>قبلی</button><button type="button" class="button secondary" id="candidate-next" ${result.page>=pages?'disabled':''}>بعدی</button></div></div></div>`;
  $('candidate-prev').onclick=()=>searchEmployees(result.page-1);$('candidate-next').onclick=()=>searchEmployees(result.page+1);
  panel.querySelectorAll('[data-candidate-profile]').forEach(button=>button.onclick=()=>{
    const row=result.rows.find(employee=>employee.id===Number(button.dataset.candidateProfile));if(!row)return;
    const existing=state.data.employees.findIndex(employee=>employee.id===row.id);
    if(existing>=0)state.data.employees[existing]=row;else state.data.employees.push(row);
    openProfile(row.id);
  });
}
