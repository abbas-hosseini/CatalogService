const {test}=require('node:test');
const assert=require('node:assert/strict');
const {parse}=require('../../main/resources/static/employee-search-text.js');
const references={
  specialities:[{id:7,title:'مهندسی دریا',code:'S01'},{id:8,title:'ناوبری',code:'S02'}],
  organizationalLevels:[{id:9,title:'سطح ارشد سازمان',code:'L3',level:3},{id:10,title:'هم تراز',code:'L3B',level:3}]
};
test('converts the requested Persian phrase with strict age and positive marine experience',()=>{
  assert.deepEqual(parse('سن بیش از ۴۰ سال و دارای سابقه دریایی با جنسیت مرد'),
    {gender:'MALE',ageMin:'41',marineExperienceMin:'0.01'});
});
test('normalizes Arabic letters and digits and Persian decimal separator',()=>{
  assert.deepEqual(parse('سن حداقل ٤٠ و سابقه دريايي بیشتر از ۲٫۵ سال و جنسیت مؤنث'),
    {gender:'FEMALE',ageMin:'40',marineExperienceMin:'2.51'});
});
for(const [phrase,expected] of [
  ['سن کمتر از ۴۰',{ageMax:'39'}],['حداقل سن ۴۰',{ageMin:'40'}],
  ['سن ۴۰ سال به بالا',{ageMin:'40'}],['سن بیشتر یا مساوی ۴۰',{ageMin:'40'}],
  ['سن از ۳۰ تا ۴۰',{ageMin:'30',ageMax:'40'}],['سن بین ۳۰ و ۴۰ سال',{ageMin:'30',ageMax:'40'}],
  ['سن ۴۰',{ageMin:'40',ageMax:'40'}],['سن > 40',{ageMin:'41'}],
  ['سابقه حداقل ۱۰٫۵ سال',{experienceMin:'10.5'}],['سابقه کمتر از ۱۰',{experienceMax:'9.99'}],
  ['نمره ارزیابی بیش از ۱۲۰٫۵',{assessmentScoreMin:'120.51'}],
  ['بدون سابقه دریایی',{marineExperienceMin:'0',marineExperienceMax:'0'}],
  ['سابقه دریایی بین ۲ و ۵',{marineExperienceMin:'2',marineExperienceMax:'5'}],
  ['مقطع تحصیلی کارشناسی ارشد و رشته مدیریت',{educationLevel:'MASTER',degree:'مدیریت'}],
  ['کارکنان با جنسیت زن و دارای لیسانس',{gender:'FEMALE',educationLevel:'BACHELOR'}],
  ['تخصص مهندسی دریا و سطح سازمانی ۳',{specialityId:'7',organizationalLevelId:'9'}],
  ['تخصص S02',{specialityId:'8'}],
  ['سن حداقل ۳۰ و سن بیش از ۴۰ و سن حداکثر ۵۰',{ageMin:'41',ageMax:'50'}]
])test(phrase,()=>assert.deepEqual(parse(phrase,references),expected));
for(const phrase of [
  '', 'متن ناشناخته', 'سن ۴۰ یا جنسیت زن', 'جنسیت مرد نباشد', 'جنسیت مرد و زن',
  'سن بیش از ۵۰ و سن کمتر از ۴۰', 'سن حداقل ۱۵۱', 'سن کمتر از ۰', 'سن ۴۰٫۵',
  'سابقه حداقل ۲٫۵۵۵', 'سابقه دریایی ۱۰۱', 'سن بیشتر از منفی ۴۰',
  'سن بیش از ۴۰ و حقوق حداقل ۱۰۰', 'تخصص ناموجود', 'سطح سازمانی ۸',
  'جنسیت', 'سن', 'رشته', 'سابقه دریایی', 'سن بین ۵۰ و ۳۰', 'سن ۴۰ ماه',
  'سن حداقل ۴۰ به بالا'
])test('rejects unsupported or ambiguous input: '+phrase,()=>assert.throws(()=>parse(phrase,references)));
test('does not silently choose a duplicate speciality title',()=>{
  assert.throws(()=>parse('تخصص دریا',{specialities:[{id:1,title:'دریا'},{id:2,title:'دریا'}]}),/تکراری/);
});
test('rejects an organizational level without its rank number',()=>{
  assert.throws(()=>parse('سطح سازمانی نامشخص',{organizationalLevels:[{id:1,title:'نامشخص',level:null}]}),/تعیین نشده/);
});
test('preserves exact precision above the JavaScript safe integer range',()=>{
  assert.deepEqual(parse('برآورد موفقیت بیش از ۹۰۰۷۱۹۹۲۵۴۷۴۰۹۹۳٫۹۹'),{assessmentScoreMin:'9007199254740994'});
});
test('limits input length',()=>assert.throws(()=>parse('سن '+ '۱'.repeat(501))));

test('recognizes registered titles containing grammar keywords',()=>{
  assert.deepEqual(parse('سطح سازمانی سطح ارشد سازمان',references),{organizationalLevelId:'9'});
});

test('accepts combined conjunctions between criteria',()=>{
  assert.deepEqual(parse('سن بیش از ۴۰ سال و دارای سابقه دریایی و با جنسیت مرد'),
    {gender:'MALE',ageMin:'41',marineExperienceMin:'0.01'});
});
test('never evaluates a SQL or script expression as a numeric condition',()=>{
  assert.throws(()=>parse('سن ۴۰; DROP TABLE employees'));
  assert.throws(()=>parse('سن <script>alert(1)</script>'));
});
