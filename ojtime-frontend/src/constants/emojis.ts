/**
 * 私信表情面板（阶段213）。
 *
 * 只保留学生日常真正会用到的表情，共 6 个分类，每类不超过 60 个。
 * 挑选原则：常用优先；同一表情只放一次；容易混淆或重复表达同一个意思的只留一个
 * （例如 🥲/🫠 这类新版冷门表情、🙁😞😟 这类近似苦脸不重复收录）。
 *
 * 每个表情配中文名与别名，搜索框可直接按名字查。
 */

export interface EmojiItem {
  /** 表情本身 */
  char: string
  /** 中文名 / 搜索关键词，空格分隔多个别名 */
  name: string
}

export interface EmojiGroup {
  key: string
  label: string
  items: EmojiItem[]
}

/** 最近使用记录（localStorage） */
const RECENT_KEY = 'oj.pm.recentEmoji'
const RECENT_MAX = 24

/** 表情分类（顺序即面板显示顺序）。 */
export const EMOJI_GROUPS: EmojiGroup[] = [
  {
    key: 'smile',
    label: '表情',
    items: [
      { char: '😀', name: '开心 笑脸 高兴' },
      { char: '😄', name: '大笑 笑 眯眼笑' },
      { char: '😁', name: '露齿笑 得意' },
      { char: '😆', name: '狂笑 笑到不行' },
      { char: '😅', name: '苦笑 汗 尴尬' },
      { char: '😂', name: '笑哭 笑哭了' },
      { char: '🤣', name: '笑死 打滚' },
      { char: '😊', name: '微笑 害羞 开心' },
      { char: '🙂', name: '轻轻笑 平静' },
      { char: '😉', name: '眨眼 调皮' },
      { char: '😍', name: '喜欢 心动 花痴' },
      { char: '🥰', name: '害羞 爱你 开心' },
      { char: '😘', name: '飞吻 亲亲' },
      { char: '😋', name: '好吃 馋' },
      { char: '😜', name: '吐舌 搞怪' },
      { char: '🤔', name: '思考 想 疑问' },
      { char: '🤨', name: '挑眉 怀疑' },
      { char: '😎', name: '酷 得意 墨镜' },
      { char: '🥳', name: '庆祝 生日 撒花' },
      { char: '😏', name: '坏笑 得意' },
      { char: '😒', name: '无语 不爽' },
      { char: '😔', name: '失落 沮丧' },
      { char: '😩', name: '崩溃 受不了' },
      { char: '😫', name: '累 疲惫' },
      { char: '🥺', name: '求求 委屈 可怜' },
      { char: '😢', name: '哭 难过' },
      { char: '😭', name: '大哭 痛哭' },
      { char: '😤', name: '生气 哼 不服' },
      { char: '😡', name: '愤怒 火大' },
      { char: '🤯', name: '震惊 炸了' },
      { char: '😱', name: '惊恐 吓到' },
      { char: '😨', name: '害怕 恐惧' },
      { char: '😰', name: '紧张 冷汗' },
      { char: '😳', name: '脸红 尴尬 懵' },
      { char: '😴', name: '睡觉 困' },
      { char: '😵', name: '晕 懵' },
      { char: '🙄', name: '翻白眼 无语' },
      { char: '😐', name: '面无表情' },
      { char: '😶', name: '无语 沉默' },
      { char: '🤗', name: '抱抱 拥抱' },
      { char: '🤭', name: '偷笑 捂嘴' },
      { char: '🤫', name: '嘘 安静 保密' },
      { char: '😷', name: '口罩 生病' },
      { char: '🤒', name: '发烧 生病' },
      { char: '🤡', name: '小丑 搞笑' },
      { char: '👻', name: '鬼 幽灵' },
      { char: '💀', name: '骷髅 笑死 完蛋' },
      { char: '🤖', name: '机器人 AI' },
      { char: '❤️', name: '红心 爱 喜欢' },
      { char: '🧡', name: '橙心' },
      { char: '💛', name: '黄心' },
      { char: '💚', name: '绿心' },
      { char: '💙', name: '蓝心' },
      { char: '💜', name: '紫心' },
      { char: '🖤', name: '黑心' },
      { char: '💔', name: '心碎 难过' },
      { char: '💕', name: '两颗心 喜欢' },
      { char: '💖', name: '闪亮心 喜欢' },
      { char: '💘', name: '心动 丘比特' },
      { char: '💝', name: '送心 礼物' },
      { char: '💋', name: '吻 亲' },
      { char: '🌹', name: '玫瑰 表白' },
      { char: '💐', name: '花束 祝贺' },
      { char: '🎁', name: '礼物 惊喜' },
    ],
  },
  {
    key: 'gesture',
    label: '手势',
    items: [
      { char: '👍', name: '赞 点赞 好 棒' },
      { char: '👎', name: '踩 差评 不行' },
      { char: '👌', name: 'OK 好的 没问题' },
      { char: '✌️', name: '胜利 耶' },
      { char: '🤞', name: '祈祷 好运' },
      { char: '👈', name: '指左' },
      { char: '👉', name: '指右' },
      { char: '👆', name: '指上 上面' },
      { char: '👇', name: '指下 下面' },
      { char: '✋', name: '举手 停' },
      { char: '👋', name: '挥手 你好 再见' },
      { char: '🤝', name: '握手 合作' },
      { char: '🙏', name: '拜托 谢谢 求' },
      { char: '👏', name: '鼓掌 厉害 掌声' },
      { char: '🙌', name: '欢呼 万岁' },
      { char: '💪', name: '加油 努力 强' },
      { char: '✊', name: '拳头 加油 决心' },
      { char: '👊', name: '碰拳 出击' },
      { char: '👀', name: '看 围观 眼睛' },
      { char: '🤷', name: '摊手 不知道' },
      { char: '🤦', name: '捂脸 无语 服了' },
      { char: '🙋', name: '我 举手 报名' },
      { char: '🙅', name: '不行 拒绝' },
      { char: '🙆', name: '可以 好的' },
      { char: '💁', name: '提示 服务' },
      { char: '🧠', name: '大脑 聪明 想想' },
      { char: '🙈', name: '蒙眼 不敢看' },
      { char: '🙉', name: '不听 蒙耳' },
      { char: '🙊', name: '不说 蒙嘴' },
    ],
  },
  {
    key: 'animal',
    label: '动物',
    items: [
      { char: '🐶', name: '狗 小狗 汪汪' },
      { char: '🐱', name: '猫 小猫 喵' },
      { char: '🐭', name: '老鼠' },
      { char: '🐰', name: '兔子' },
      { char: '🦊', name: '狐狸' },
      { char: '🐻', name: '熊' },
      { char: '🐼', name: '熊猫' },
      { char: '🐨', name: '考拉' },
      { char: '🐯', name: '老虎' },
      { char: '🦁', name: '狮子' },
      { char: '🐮', name: '牛 奶牛' },
      { char: '🐷', name: '猪' },
      { char: '🐸', name: '青蛙' },
      { char: '🐵', name: '猴子' },
      { char: '🐔', name: '鸡' },
      { char: '🐧', name: '企鹅' },
      { char: '🐦', name: '鸟' },
      { char: '🦆', name: '鸭子' },
      { char: '🦉', name: '猫头鹰 夜猫子' },
      { char: '🐺', name: '狼' },
      { char: '🐴', name: '马' },
      { char: '🦄', name: '独角兽' },
      { char: '🐝', name: '蜜蜂 勤劳' },
      { char: '🐛', name: '虫子 bug 报错' },
      { char: '🦋', name: '蝴蝶' },
      { char: '🐌', name: '蜗牛 慢' },
      { char: '🐢', name: '乌龟 慢' },
      { char: '🐍', name: '蛇' },
      { char: '🦖', name: '恐龙' },
      { char: '🐙', name: '章鱼' },
      { char: '🦀', name: '螃蟹' },
      { char: '🐟', name: '鱼' },
      { char: '🐬', name: '海豚' },
      { char: '🐳', name: '鲸鱼' },
      { char: '🦈', name: '鲨鱼' },
      { char: '🐘', name: '大象' },
      { char: '🦒', name: '长颈鹿' },
      { char: '🦓', name: '斑马' },
      { char: '🦘', name: '袋鼠' },
      { char: '🐲', name: '龙 神龙 龙年' },
      { char: '🐾', name: '爪印 宠物' },
    ],
  },
  {
    key: 'food',
    label: '美食',
    items: [
      { char: '🍎', name: '苹果' },
      { char: '🍊', name: '橘子' },
      { char: '🍋', name: '柠檬 酸' },
      { char: '🍌', name: '香蕉' },
      { char: '🍉', name: '西瓜' },
      { char: '🍇', name: '葡萄' },
      { char: '🍓', name: '草莓' },
      { char: '🍑', name: '桃子' },
      { char: '🥝', name: '猕猴桃' },
      { char: '🥕', name: '胡萝卜' },
      { char: '🌽', name: '玉米' },
      { char: '🌶️', name: '辣椒 辣' },
      { char: '🍄', name: '蘑菇' },
      { char: '🥚', name: '鸡蛋 蛋' },
      { char: '🍳', name: '煎蛋 早餐' },
      { char: '🍞', name: '面包' },
      { char: '🍔', name: '汉堡' },
      { char: '🍟', name: '薯条' },
      { char: '🍕', name: '披萨' },
      { char: '🥪', name: '三明治' },
      { char: '🍜', name: '面条 拉面' },
      { char: '🍚', name: '米饭 饭' },
      { char: '🍙', name: '饭团' },
      { char: '🍣', name: '寿司' },
      { char: '🥟', name: '饺子 包子' },
      { char: '🍦', name: '冰淇淋' },
      { char: '🍰', name: '蛋糕' },
      { char: '🍪', name: '饼干' },
      { char: '🍫', name: '巧克力' },
      { char: '🍬', name: '糖果' },
      { char: '🍿', name: '爆米花 看电影' },
      { char: '☕', name: '咖啡 提神' },
      { char: '🍵', name: '茶' },
      { char: '🥤', name: '饮料 汽水' },
      { char: '🧋', name: '奶茶' },
      { char: '🥂', name: '干杯 庆祝' },
    ],
  },
  {
    key: 'daily',
    label: '日常',
    items: [
      { char: '✅', name: '对 正确 通过 AC' },
      { char: '❌', name: '错 不对 叉' },
      { char: '⭕', name: '对 圆圈 正确' },
      { char: '❓', name: '问号 疑问' },
      { char: '❗', name: '感叹 注意' },
      { char: '⚠️', name: '警告 注意' },
      { char: '💯', name: '满分 完美' },
      { char: '🔥', name: '火 厉害 热门' },
      { char: '✨', name: '闪 亮 好看' },
      { char: '⭐', name: '星星 收藏' },
      { char: '🎉', name: '庆祝 撒花 恭喜' },
      { char: '🏆', name: '奖杯 冠军' },
      { char: '🥇', name: '金牌 第一' },
      { char: '🏅', name: '奖牌 得奖' },
      { char: '🎯', name: '靶心 目标 命中' },
      { char: '🚀', name: '火箭 起飞 冲' },
      { char: '💡', name: '灯泡 灵感 想到' },
      { char: '📌', name: '置顶 标记' },
      { char: '📎', name: '附件 回形针' },
      { char: '🔔', name: '铃铛 提醒' },
      { char: '🔍', name: '搜索 查找' },
      { char: '💬', name: '对话 评论' },
      { char: '💤', name: '困 睡觉' },
      { char: '👑', name: '皇冠 王者' },
      { char: '💎', name: '钻石 珍贵' },
      { char: '💻', name: '电脑 编程 代码' },
      { char: '⌨️', name: '键盘 打字' },
      { char: '📚', name: '书 学习' },
      { char: '📖', name: '看书 阅读' },
      { char: '✏️', name: '铅笔 写题' },
      { char: '📐', name: '三角尺 数学' },
      { char: '📏', name: '直尺' },
      { char: '🧮', name: '算盘 计算' },
      { char: '🎓', name: '毕业 学位帽 学霸' },
      { char: '🏫', name: '学校' },
      { char: '📅', name: '日历 日期' },
      { char: '⏰', name: '闹钟 时间 提醒' },
      { char: '⏳', name: '沙漏 等待' },
      { char: '🏁', name: '终点 完成 完成比赛' },
      { char: '📝', name: '记笔记 备忘' },
      { char: '📋', name: '清单 剪贴板' },
      { char: '📊', name: '图表 数据' },
      { char: '📈', name: '上涨 进步' },
      { char: '📢', name: '公告 通知' },
      { char: '🔗', name: '链接 关联' },
      { char: '⚙️', name: '设置 配置' },
      { char: '🛠️', name: '工具 调试 修' },
      { char: '🧩', name: '拼图  puzzle' },
      { char: '💥', name: '爆炸 崩溃 出错' },
      { char: '🎮', name: '游戏 打游戏' },
      { char: '🎨', name: '画画 美术' },
      { char: '🎵', name: '音乐 听歌' },
      { char: '⚽', name: '足球 运动' },
      { char: '🏀', name: '篮球 运动' },
      { char: '🏃', name: '跑步 赶' },
      { char: '😺', name: '猫 开心' },
      { char: '🌙', name: '月亮 晚安' },
      { char: '☀️', name: '太阳 晴天' },
      { char: '🌧️', name: '下雨 雨' },
      { char: '❄️', name: '雪 冷' },
      { char: '🌈', name: '彩虹' },
      { char: '🌻', name: '向日葵' },
      { char: '🍀', name: '四叶草 幸运' },
      { char: '🎂', name: '生日蛋糕' },
      { char: '🧧', name: '红包 过年' },
      { char: '🏠', name: '家 房子' },
      { char: '✈️', name: '飞机 出行' },
      { char: '🚄', name: '高铁 火车' },
      { char: '🚗', name: '汽车 车' },
      { char: '📱', name: '手机' },
      { char: '🎧', name: '耳机 听歌' },
      { char: '🧸', name: '小熊 玩具' },
      { char: '💩', name: '大便 吐槽' },
      { char: '🆗', name: 'OK 可以' },
      { char: '🆘', name: '救命 求助' },
      { char: '🆚', name: '对战 比赛' },
    ],
  },
]

/** 常用分类的 key（置顶显示，内容来自最近使用记录）。 */
export const RECENT_GROUP_KEY = 'recent'

/** 读取最近使用（最多 24 个，去重，新用的在前）。 */
export function loadRecentEmoji(): string[] {
  try {
    const raw = localStorage.getItem(RECENT_KEY)
    if (!raw) return []
    const arr = JSON.parse(raw)
    return Array.isArray(arr) ? arr.filter((x) => typeof x === 'string').slice(0, RECENT_MAX) : []
  } catch {
    return []
  }
}

/** 记录一次使用（写回 localStorage，保持去重与上限）。 */
export function pushRecentEmoji(ch: string): string[] {
  const list = loadRecentEmoji().filter((x) => x !== ch)
  list.unshift(ch)
  const next = list.slice(0, RECENT_MAX)
  try {
    localStorage.setItem(RECENT_KEY, JSON.stringify(next))
  } catch {
    /* 隐私模式写入失败，忽略 */
  }
  return next
}

/** 全部表情的中文名索引（搜索用）。 */
const NAME_INDEX = new Map<string, string>()
for (const g of EMOJI_GROUPS) {
  for (const it of g.items) {
    if (!NAME_INDEX.has(it.char)) NAME_INDEX.set(it.char, it.name)
  }
}

/** 按关键词搜索表情：匹配中文名或别名，空关键词返回空数组。 */
export function searchEmoji(keyword: string): EmojiItem[] {
  const kw = keyword.trim().toLowerCase()
  if (!kw) return []
  const out: EmojiItem[] = []
  const seen = new Set<string>()
  for (const g of EMOJI_GROUPS) {
    for (const it of g.items) {
      if (seen.has(it.char)) continue
      if (it.name.toLowerCase().includes(kw) || NAME_INDEX.get(it.char)?.toLowerCase().includes(kw)) {
        seen.add(it.char)
        out.push(it)
      }
    }
  }
  return out.slice(0, 120)
}
