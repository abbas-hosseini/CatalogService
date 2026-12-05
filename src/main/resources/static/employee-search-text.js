'use strict';

// A bounded, local grammar: unrecognized or contradictory clauses never execute a partial search.
const employeeTextSearch = (() => {
  const normalize = value => String(value ?? '').normalize('NFKC')
    .replace(/[۰-۹]/g,c=>String(c.charCodeAt(0)-1776)).replace(/[٠-٩]/g,c=>String(c.charCodeAt(0)-1632))
    .replace(/ي|ى/g,'ی').replace(/ك/g,'ک').replace(/ۀ|ة/g,'ه').replace(/ؤ/g,'و')
    .replace(/[\u064b-\u065f\u0670\u0640]/g,'').replace(/[\u200c\u200d]/g,' ')
    .replace(/٫/g,'.').replace(/[،,؛;\n]/g,' و ').replace(/[:«»"]/g,' ')
    .replace(/\s+/g,' ').trim().toLowerCase();
  const fail = message => { throw new Error(message); };
  const trimClause = value => value.trim().replace(/^(?:(?:و|با|دارای|که|است|باشد|باشند|هستند)(?:\s+|$))+$/u,'')
    .replace(/^(?:(?:و|با|دارای|که|برابر با|برابر|مساوی با|مساوی)\s+)+/u,'')
    .replace(/(?:\s+(?:و|با|دارای|است|باشد|باشند|هستند))+$/u,'').trim();
  const education = {
    'زیر دیپلم':'BELOW_DIPLOMA','دیپلم':'DIPLOMA','فوق دیپلم':'ASSOCIATE','کاردانی':'ASSOCIATE',
    'لیسانس':'BACHELOR','کارشناسی':'BACHELOR','فوق لیسانس':'MASTER','کارشناسی ارشد':'MASTER','ارشد':'MASTER',
    'دکتری':'DOCTORATE','دکترا':'DOCTORATE'
  };
  const gender = {'مرد':'MALE','مردان':'MALE','مذکر':'MALE','آقا':'MALE','آقایان':'MALE',
    'زن':'FEMALE','زنان':'FEMALE','مونث':'FEMALE','خانم':'FEMALE','خانم ها':'FEMALE'};
  const educationPattern = Object.keys(education).sort((a,b)=>b.length-a.length).join('|');
  const genderPattern = Object.keys(gender).sort((a,b)=>b.length-a.length).join('|');
  const numberPattern = '\\d+(?:\\.\\d+)?';
  const numericSpecs = {
    age:{title:'سن',scale:1n,max:150n},
    experience:{title:'سابقهٔ محاسبه‌شده',scale:100n,max:30000n},
    marineExperience:{title:'سابقهٔ دریایی',scale:100n,max:10000n},
    assessmentScore:{title:'برآورد موفقیت',scale:100n,max:null}
  };
  const lowerInclusive=['حداقل','دست کم','کمینه','بیشتر یا مساوی','بیش از یا مساوی','بزرگتر یا مساوی','>=','≥'];
  const upperInclusive=['حداکثر','حد اکثر','بیشینه','کمتر یا مساوی','کوچکتر یا مساوی','<=','≤','تا'];
  const lowerExclusive=['بیش از','بیشتر از','بالاتر از','بالای','بزرگتر از','بیشتر','بالاتر','>'];
  const upperExclusive=['کمتر از','پایین تر از','کوچکتر از','زیر','کمتر','<'];
  const numericOperators=[...lowerInclusive,...upperInclusive,...lowerExclusive,...upperExclusive,'دقیقا','دقیقاً','=']
    .sort((a,b)=>b.length-a.length).join('|');
  const marker = new RegExp('(?<![\\p{L}\\p{N}])(?:'
    +'(?:(?:حداقل|حداکثر)\\s+)?(?:سن|سابقه\\s+(?:دریایی|دریا|محاسبه شده|کاری|کار|خدمت)|تجربه دریایی|سابقه|برآورد موفقیت|نمره ارزیابی)'
    +'|(?:(?:دارای|بدون|فاقد|با)\\s+)(?:سابقه|تجربه)\\s+(?:دریایی|دریا)'
    +'|(?:جنسیت\\s+)?(?:'+genderPattern+')|جنسیت'
    +'|(?:(?:مقطع(?: تحصیلی)?|مدرک(?: تحصیلی)?)\\s+)?(?:'+educationPattern+')'
    +'|مقطع تحصیلی|مقطع|مدرک تحصیلی|مدرک|رشته تحصیلی|رشته'
    +'|تخصص|متخصص(?: در)?|سطح سازمانی'
    +')(?![\\p{L}\\p{N}])','gu');

  function units(raw,spec){
    const [integer,fraction='']=raw.split('.');
    if(integer.length>100||fraction.length>(spec.scale===1n?0:2))fail(`عدد «${raw}» برای ${spec.title} معتبر نیست.`);
    const value=BigInt(integer)*spec.scale+BigInt(spec.scale===1n?'0':fraction.padEnd(2,'0'));
    if(value<0n||(spec.max!==null&&value>spec.max))fail(`عدد ${spec.title} خارج از محدودهٔ مجاز است.`);
    return value;
  }
  function format(value,scale){
    if(scale===1n)return String(value);
    return `${value/100n}.${String(value%100n).padStart(2,'0')}`.replace(/\.?0+$/,'');
  }
  function parse(text,references={}){
    if(String(text??'').length>500)fail('متن جست‌وجو باید حداکثر ۵۰۰ نویسه باشد.');
    const source=normalize(text);
    if(!source)fail('عبارت موردنظر برای جست‌وجو را وارد کنید.');
    // OR cannot be represented by the existing AND filters; only allow it inside inclusive comparisons.
    const disjunction=source.replace(/(?:بیشتر|بیش از|بزرگتر|کمتر|کوچکتر) یا مساوی/g,'');
    if(/(?:^|\s)(?:یا|نه|نیست|نباشد|نباشند|غیر از|به جز)(?:\s|$)/u.test(disjunction))
      fail('شرط‌های «یا» و شرط‌های منفی در این جست‌وجو پشتیبانی نمی‌شوند؛ معیارهای مثبت را با «و» بنویسید.');
    // Keep known reference titles intact even when they contain a word such as «ارشد».
    const referenceSpans=[];
    for(const [label,rows] of [['(?:تخصص|متخصص(?: در)?)',references.specialities],['سطح سازمانی',references.organizationalLevels]]){
      const names=(rows||[]).flatMap(row=>[row.title,row.code]).filter(Boolean).map(normalize).sort((a,b)=>b.length-a.length);
      if(!names.length)continue;
      const escaped=names.map(name=>name.replace(/[.*+?^${}()|[\]\\]/g,'\\$&'));
      const pattern=new RegExp('(?<![\\p{L}\\p{N}])'+label+'\\s+(?:'+escaped.join('|')+')(?![\\p{L}\\p{N}])','gu');
      for(const match of source.matchAll(pattern))referenceSpans.push([match.index,match.index+match[0].length]);
    }
    const matches=[...source.matchAll(marker)].filter(match=>!referenceSpans.some(([start,end])=>match.index>start&&match.index<end));
    if(!matches.length)fail('معیاری تشخیص داده نشد؛ مثلاً بنویسید «سن بیش از ۴۰ و جنسیت مرد».');
    const prefix=source.slice(0,matches[0].index).trim();
    if(prefix&&!/^(?:(?:لطفا|افراد|کارکنان|کارمندان|کارمند|با|دارای|که)\s*)+$/u.test(prefix))
      fail(`بخش «${prefix}» قابل تشخیص نیست.`);
    const filters={},ranges={};
    const set=(key,value,title)=>{
      if(filters[key]!==undefined&&filters[key]!==String(value))fail(`برای ${title} چند مقدار متفاوت وارد شده است.`);
      filters[key]=String(value);
    };
    const addRange=(key,min,max)=>{
      const spec=numericSpecs[key],range=ranges[key]??{};
      if(min!==null)range.min=range.min===undefined||min>range.min?min:range.min;
      if(max!==null)range.max=range.max===undefined||max<range.max?max:range.max;
      if((range.min!==undefined&&(range.min<0n||(spec.max!==null&&range.min>spec.max)))||
         (range.max!==undefined&&(range.max<0n||(spec.max!==null&&range.max>spec.max)))||
         (range.min!==undefined&&range.max!==undefined&&range.min>range.max))
        fail(`شرط‌های ${spec.title} با هم سازگار نیستند یا خارج از محدوده‌اند.`);
      ranges[key]=range;
    };
    function numeric(key,value){
      const spec=numericSpecs[key];
      const range=new RegExp('^(?:(بین|از)\\s+)?('+numberPattern+')\\s*(?:سال\\s*)?(تا|الی|و)\\s*('+numberPattern+')(?:\\s*سال)?$','u').exec(value);
      if(range){
        if(range[3]==='و'&&range[1]!=='بین')fail(`بازهٔ ${spec.title} را به شکل «بین ۳۰ و ۴۰» بنویسید.`);
        addRange(key,units(range[2],spec),units(range[4],spec));return;
      }
      const single=new RegExp('^(?:('+numericOperators+')\\s*)?('+numberPattern+')(?:\\s*سال(?:ه)?)?(?:\\s*(به بالا|به پایین|و بیشتر|و کمتر))?$','u').exec(value);
      if(!single)fail(`شرط ${spec.title} «${value}» قابل تشخیص نیست؛ از عدد، حداقل، حداکثر، بیش از، کمتر از یا بازه استفاده کنید.`);
      const op=single[1]||'',suffix=single[3]||'',n=units(single[2],spec);
      if(op&&suffix)fail(`برای ${spec.title} فقط یک نوع مقایسه بنویسید.`);
      if(lowerInclusive.includes(op)||['به بالا','و بیشتر'].includes(suffix))addRange(key,n,null);
      else if(upperInclusive.includes(op)||['به پایین','و کمتر'].includes(suffix))addRange(key,null,n);
      else if(lowerExclusive.includes(op))addRange(key,n+1n,null);
      else if(upperExclusive.includes(op))addRange(key,null,n-1n);
      else addRange(key,n,n);
    }
    for(let i=0;i<matches.length;i++){
      const head=matches[i][0],tail=trimClause(source.slice(matches[i].index+head.length,matches[i+1]?.index??source.length));
      const whole=trimClause(head+' '+tail);
      let key=head.includes('دریا')?'marineExperience':head.includes('سن')&&!head.includes('لیسانس')?'age':
        head.includes('سابقه')?'experience':/برآورد موفقیت|نمره ارزیابی/u.test(head)?'assessmentScore':null;
      if(key){
        if(key==='marineExperience'&&!tail&&/^(?:دارای|با|بدون|فاقد) /u.test(head)){
          if(/^(?:بدون|فاقد) /u.test(head))addRange(key,0n,0n);else addRange(key,1n,null);
        }else{
          if(/^(?:بدون|فاقد) /u.test(head))fail('برای سابقهٔ دریایی منفی، فقط «بدون سابقه دریایی» بنویسید.');
          const before=/^(حداقل|حداکثر) /u.exec(head)?.[1];
          numeric(key,(before?before+' ':'')+tail);
        }
        continue;
      }
      const genderValue=whole.replace(/^جنسیت\s*/u,'');
      if(Object.hasOwn(gender,genderValue)){set('gender',gender[genderValue],'جنسیت');continue;}
      const educationValue=whole.replace(/^(?:مقطع(?: تحصیلی)?|مدرک(?: تحصیلی)?)\s*/u,'');
      if(Object.hasOwn(education,educationValue)){set('educationLevel',education[educationValue],'مقطع تحصیلی');continue;}
      if(/^رشته(?: تحصیلی)?$/u.test(head)){
        if(!tail||tail.length>200)fail('نام رشتهٔ تحصیلی را بعد از «رشته» بنویسید (حداکثر ۲۰۰ نویسه).');
        set('degree',tail,'رشتهٔ تحصیلی');continue;
      }
      if(/^(?:تخصص|متخصص(?: در)?|سطح سازمانی)$/u.test(head)){
        const isLevel=head==='سطح سازمانی',rows=references[isLevel?'organizationalLevels':'specialities']||[];
        let found;
        if(isLevel&&/^\d+$/u.test(tail)){
          found=rows.filter(row=>row.level!=null&&String(row.level)===String(BigInt(tail)));
          // All titles at the same numeric level have identical search semantics.
          found=found.slice(0,1);
        }else found=rows.filter(row=>normalize(row.title)===tail||normalize(row.code)===tail);
        if(!tail||found.length===0)fail(`${isLevel?'سطح سازمانی':'تخصص'} «${tail}» یافت نشد؛ عنوان یا کد ثبت‌شده را بنویسید.`);
        if(found.length>1)fail(`عنوان «${tail}» تکراری است؛ از کد دقیق استفاده کنید.`);
        if(isLevel&&found[0].level==null)fail('عدد این سطح سازمانی تعیین نشده است.');
        set(isLevel?'organizationalLevelId':'specialityId',found[0].id,isLevel?'سطح سازمانی':'تخصص');continue;
      }
      fail(`بخش «${whole}» قابل تشخیص نیست؛ نام معیار و مقدار آن را روشن‌تر بنویسید.`);
    }
    for(const [key,range] of Object.entries(ranges)){
      if(range.min!==undefined)filters[key+'Min']=format(range.min,numericSpecs[key].scale);
      if(range.max!==undefined)filters[key+'Max']=format(range.max,numericSpecs[key].scale);
    }
    if(!Object.keys(filters).length)fail('هیچ معیار معتبری تشخیص داده نشد.');
    return filters;
  }
  return {parse};
})();
if(typeof module!=='undefined'&&module.exports)module.exports=employeeTextSearch;
