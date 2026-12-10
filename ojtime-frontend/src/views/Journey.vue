<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import request from '@/api/request'
import { useUserStore } from '@/stores/user'

interface Problem { id:number; pid:string; title:string }
interface Stage { title:string; material:string; problems:number[] }
interface RouteDraft { goal:string; evidence:string; uncertainty:string; stages:Stage[] }
interface Assignment { contest_id:number; teacher_id:number; student_id:number; username:string; scope:string; finished:boolean; published_at:string|null; goal:string; end_at:string }
interface Item extends Problem { attempts:number; passed_at:string|null; help_reported:boolean; help_seen_at:string|null }
interface Detail { assignment:Assignment; results:(Problem & {attempts:number;pending:number;passed:boolean;later_passed:boolean;later_viewed:boolean})[];
  stages:{id:number;title:string;material?:string;state:string;items?:Item[]}[] }
const user=useUserStore()
const teacher=computed(()=>user.can('contest.create'))
const rows=ref<Assignment[]>([]), classes=ref<{id:number;name:string}[]>([]), roster=ref<{id:number;username:string}[]>([])
const clazz=ref<number>(), selected=ref<number[]>([]), scope=ref(''), minutes=ref(45)
const pool=ref<Problem[]>([]), common=ref<number[]>([]), overrides=ref<Record<number,number[]>>({})
const detail=ref<Detail>(), draft=ref<RouteDraft>(), busy=ref(''), creating=ref(false), query=ref('')
function changedKey(){
  const bytes=crypto.getRandomValues(new Uint8Array(16))
  bytes[6]=((bytes[6]??0)&15)|64;bytes[8]=((bytes[8]??0)&63)|128
  const hex=Array.from(bytes,b=>b.toString(16).padStart(2,'0')).join('')
  return [hex.slice(0,8),hex.slice(8,12),hex.slice(12,16),hex.slice(16,20),hex.slice(20)].join('-')
}
let key=changedKey()
watch([clazz,scope,minutes,common,selected,overrides],()=>{key=changedKey()},{deep:true,flush:'sync'})
const base='/journey'
const get=<T,>(path:string)=>request.get<unknown,T>(base+path)
const post=<T,>(path:string,data?:unknown)=>request.post<unknown,T>(base+path,data,{timeout:150000})
const blank=():RouteDraft=>({goal:'',evidence:'',uncertainty:'',stages:[{title:'',material:'',problems:[]}]})
function merge(problems:Problem[]) {pool.value=Array.from(new Map([...pool.value,...problems].map(p=>[p.id,p])).values())}
async function run(label:string,fn:()=>Promise<void>){
  if(busy.value)return
  busy.value=label
  try {await fn()} catch(e){if(e!=='cancel' && e!=='close') ElMessage.error(e instanceof Error?e.message:'操作失败，请重试')}
  finally{busy.value=''}
}
async function refresh(){rows.value=await get<Assignment[]>('')}
async function load(id:number){detail.value=await get<Detail>('/'+id)}
async function open(id:number){await load(id);draft.value=undefined;creating.value=false}
async function start(){
  classes.value=await get<typeof classes.value>('/classes')
  creating.value=true; detail.value=undefined;draft.value=undefined
  await loadPool()
}
// 预加载题库（修复「公共题单下拉只能看到少部分题目」）
async function loadPool(){
  try{ merge(await get<Problem[]>('/problems?q=')) } catch(e){ /* 预加载失败不阻断流程 */ }
}
async function members(){
  selected.value=[];overrides.value={};roster.value=[]
  if(clazz.value) roster.value=await get<typeof roster.value>('/classes/'+clazz.value+'/students')
}
// 全选/取消全选本班学生（修复「摸底考试只能一个一个添加」）
const allSelected=computed(()=>roster.value.length>0 && selected.value.length===roster.value.length)
function toggleAll(){
  selected.value = allSelected.value ? [] : roster.value.map(s=>s.id)
  overrides.value={}
}
async function search(){
  const q=query.value.trim()
  if(!q){ ElMessage.warning('请先输入题号或题名'); return }
  const found=await get<Problem[]>('/problems?q='+encodeURIComponent(q))
  if(!found.length){ ElMessage.warning('没有找到匹配的题目，换个题号或关键字试试'); return }
  merge(found)
  ElMessage.success(`找到 ${found.length} 道题，已加入可选列表`)
}
async function generate(){const picks=await post<Problem[]>('/sheet',{scope:scope.value});merge(picks);common.value=picks.map(p=>p.id)}
async function assign(){
  await post('/batch',{key,clazz:clazz.value,scope:scope.value,minutes:minutes.value,sheets:selected.value.map(student=>({student,problems:overrides.value[student]??common.value}))})
  creating.value=false;selected.value=[];overrides.value={};common.value=[];await refresh();ElMessage.success('摸底已发给学生')
}
async function suggest(){
  const d=await post<{route:RouteDraft;choices:Problem[]}>('/'+detail.value!.assignment.contest_id+'/draft')
  merge(d.choices);draft.value=d.route
}
async function publish(){const id=detail.value!.assignment.contest_id;await post('/'+id+'/publish',draft.value);await open(id);await refresh();ElMessage.success('学生现在可以查看路线')}
async function finish(){const id=detail.value!.assignment.contest_id;await ElMessageBox.confirm('交卷后，本次摸底将停止接收提交。','确认交卷');await post('/'+id+'/finish');await load(id);await refresh()}
function status(a:Assignment){return a.published_at?'已发布路线':a.finished?'摸底已结束':'摸底进行中'}
function choices(ids:number[]){return pool.value.filter(x=>ids.includes(x.id))}
onMounted(()=>run('读取',refresh))
</script>

<template>
<main class="journey" v-loading="!!busy" :element-loading-text="busy">
<header><h1>个人训练</h1><el-button v-if="teacher" type="primary" @click="run('读取班级',start)">安排摸底</el-button></header>
<section v-if="creating">
<h2>安排一次摸底</h2>
<label>班级 <el-select v-model="clazz" placeholder="选择班级" @change="run('读取学生',members)"><el-option v-for="c in classes" :key="c.id" :value="c.id" :label="c.name"/></el-select></label>
<label>参加学生 <span class="inline"><el-button size="small" @click="toggleAll">{{ allSelected ? '取消全选' : '全选本班' }}</el-button><span class="hint">已选 {{ selected.length }} / {{ roster.length }} 人</span></span>
<el-select v-model="selected" multiple filterable placeholder="选择本次参加的学生"><el-option v-for="s in roster" :key="s.id" :value="s.id" :label="s.username"/></el-select></label>
<label>摸底范围 <el-input v-model="scope" maxlength="200" placeholder="例如：循环、数组和基础模拟"/></label>
<label>限时（分钟） <el-input-number v-model="minutes" :min="1" :max="1440"/></label>
<el-button :disabled="!scope.trim()" @click="run('正在拟定公共题单',generate)">AI 拟题</el-button>
<label>从题库补选 <span class="inline"><el-input v-model="query" placeholder="输入题号或题名"/><el-button @click="run('搜索题目',search)">查找</el-button></span></label>
<label>公共题单 <el-select v-model="common" multiple filterable placeholder="从下方题库池中选择题（已加载全部公开题）"><el-option v-for="p in pool" :key="p.id" :value="p.id" :label="p.pid+' '+p.title"/></el-select></label>
<p v-if="pool.length" class="hint">已加载 {{ pool.length }} 道可选题目</p>
<div v-for="s in roster.filter(x=>selected.includes(x.id))" :key="s.id" class="personal"><strong>{{s.username}}</strong>
<el-button v-if="!overrides[s.id]" link @click="overrides[s.id]=[...common]">单独换题</el-button>
<template v-else><el-select v-model="overrides[s.id]" multiple filterable><el-option v-for="p in pool" :key="p.id" :value="p.id" :label="p.pid+' '+p.title"/></el-select><el-button link @click="delete overrides[s.id]">恢复公共题单</el-button></template></div>
<footer><el-button @click="creating=false">返回</el-button><el-button type="primary" :disabled="!selected.length || !scope.trim() || !selected.every(id=>(overrides[id]??common).length)" @click="run('发布摸底',assign)">发布并开始计时</el-button></footer>
</section>
<template v-else-if="detail">
<el-button link @click="detail=undefined;draft=undefined;run('刷新',refresh)">← 返回全部训练</el-button>
<section><header><h2>{{detail.assignment.scope}}</h2><el-tag>{{status(detail.assignment)}}</el-tag></header>
<p>{{detail.assignment.username}} · 截止 {{new Date(detail.assignment.end_at).toLocaleString()}}</p>
<router-link :to="'/contests/'+detail.assignment.contest_id">进入摸底作业</router-link>
<el-button v-if="!detail.assignment.finished && detail.assignment.student_id===user.userInfo?.id" link @click="run('交卷',finish)">提前交卷</el-button>
<el-button link @click="run('刷新进度',()=>load(detail!.assignment.contest_id))">刷新进度</el-button>
<table v-if="detail.results.length"><thead><tr><th>题目</th><th>交卷时</th><th>交卷后</th></tr></thead><tbody><tr v-for="p in detail.results" :key="p.id"><td><router-link :to="'/problems/'+p.pid">{{p.title}}</router-link></td><td>{{p.passed?'通过':p.pending?'评测中':p.attempts?'尝试未通过':'未提交'}}</td><td>{{p.later_passed?'已通过':'暂无通过'}}{{p.later_viewed?' · 查看过题解':''}}</td></tr></tbody></table>
</section>
<section v-if="teacher && detail.assignment.teacher_id===user.userInfo?.id && detail.assignment.finished && !detail.assignment.published_at">
<header><h2>审核个人路线</h2><el-button @click="run('AI 正在整理草案',suggest)">生成草案</el-button></header>
<el-button v-if="!draft" link @click="draft=blank()">手动拟定</el-button>
<template v-if="draft">
<label>学习目标 <el-input v-model="draft.goal"/></label><label>做题依据与安排理由 <el-input v-model="draft.evidence" type="textarea"/></label>
<label>不确定之处或内容缺口 <el-input v-model="draft.uncertainty" type="textarea"/></label>
<label>从题库补选 <span class="inline"><el-input v-model="query" placeholder="题号或题名"/><el-button @click="run('搜索题目',search)">查找</el-button></span></label>
<article v-for="(s,n) in draft.stages" :key="n"><h3>阶段 {{n+1}}</h3><label>名称 <el-input v-model="s.title"/></label><label>讲解安排或学习材料 <el-input v-model="s.material" type="textarea"/></label>
<label>练习题（按选择顺序）<el-select v-model="s.problems" multiple filterable><el-option v-for="p in pool" :key="p.id" :value="p.id" :label="p.pid+' '+p.title"/></el-select></label>
<p>{{s.problems.map(id=>choices([id])[0]?.title).join(' → ')}}</p><el-button v-if="n>0" link @click="draft.stages.splice(n-1,0,...draft.stages.splice(n,1))">上移</el-button><el-button link @click="draft.stages.splice(n,1)">移除阶段</el-button></article>
<footer><el-button @click="draft.stages.push({title:'',material:'',problems:[]})">增加阶段</el-button><el-button type="primary" @click="run('发布路线',publish)">确认并发布</el-button></footer></template>
</section>
<section v-if="detail.assignment.published_at"><h2>{{detail.assignment.goal}}</h2>
<article v-for="(s,n) in detail.stages" :key="s.id"><h3>{{n+1}}. {{s.title}} <small>{{s.state==='locked'?'待开始':s.state==='done'?'已完成':'进行中'}}</small></h3><p v-if="s.material" class="material">{{s.material}}</p>
<div v-for="p in s.items" :key="p.id" class="item"><router-link :to="'/problems/'+p.pid">{{p.pid}} {{p.title}}</router-link>
<span>{{p.passed_at?'已通过':p.attempts?'尝试未通过':'未开始'}}{{p.help_seen_at?' · 看过题解':''}}{{p.help_reported?' · 自报获得帮助':''}}</span>
<el-button v-if="detail.assignment.student_id===user.userInfo?.id && !p.help_reported" link @click="run('记录帮助',async()=>{const id=detail!.assignment.contest_id;await post('/'+id+'/help/'+p.id);await load(id)})">我参考了其他资料</el-button>
</div></article></section>
</template>
<section v-else><h2>{{teacher?'学生训练记录':'我的学习路线'}}</h2><p v-if="!rows.length">{{teacher?'还没有训练记录，可以先安排一次摸底。':'老师发给你的摸底和学习路线将显示在这里。'}}</p><button v-for="a in rows" :key="a.contest_id" class="entry" @click="run('读取路线',()=>open(a.contest_id))"><b>{{a.scope}}</b><span>{{a.username}} · {{status(a)}}</span></button></section>
</main></template>
<style scoped>
.journey{max-width:900px;margin:24px auto;padding:0 16px;color:var(--el-text-color-primary)}header,footer,.inline,.item,.personal{display:flex;align-items:center;gap:12px;flex-wrap:wrap}header{justify-content:space-between}section,article{padding:20px;margin:16px 0;border:1px solid var(--el-border-color);border-radius:10px}h1,h2,h3{margin:.3em 0 .6em}label{display:grid;gap:5px;margin:12px 0}.inline .el-input{flex:1}.personal,.item,footer{margin-top:12px}.entry{display:flex;align-items:center;justify-content:space-between;gap:10px;padding:14px 6px;width:100%;border:0;border-bottom:1px solid var(--el-border-color);background:transparent;color:inherit;cursor:pointer}small,.item span{color:var(--el-text-color-secondary)}table{width:100%;margin-top:16px;text-align:left}td,th{padding:6px}a{color:var(--el-color-primary)}.material{white-space:pre-wrap}
</style>
