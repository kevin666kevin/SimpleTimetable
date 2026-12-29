// Use the same local parser for recognized lines, pasted text and WebKit cards.
// This script receives plain strings as arguments. Never evaluate a page's text.
function parseSchedule(source) {
    const colors = [0x4665D8,0xA94A75,0x237B73,0x8754BF,0xB56539,0x3C749E,0x547C38,0xAD4760]
    const codes = /[A-Za-z]{1,6}\d{5,}(?:[_-]\d{1,4})?/
    const prefix = /^(?:课程名称|课程名|课程|任课教师|授课教师|教师|老师|上课地点|地点|教室|上课时间|时间)\s*[:：]\s*/
    const period = '(?:第)?(\\d{1,2})(?:[-~至到](\\d{1,2}))?(?!\\d)节?'
    const day = '(?:星期|周|礼拜|星)([一二三四五六日天七1-7])'
    const weeks = '(?:第)?([0-9,、~至到-]+)(?:([单双])周|周(?:\\(?([单双])周?\\)?)?)'
    const sep = '[>»|/,:;()\\[\\]]*'
    const wd = new RegExp(weeks + sep + day + sep + period, 'g')
    const dw = new RegExp(day + sep + period + sep + weeks, 'g')
    function slots(line) {
        const input = line.replace(/\s+/g,'').replace(/[lI](?=[\d周节-])/g,'1').replace(/(\d)[Oo](?=[\d周节-])/g,'$10')
        const list = []
        let match
        for (const re of [wd, dw]) {
            re.lastIndex = 0
            while ((match = re.exec(input))) {
                const [,range,a,b,d,s,e] = re === wd ? match :
                    [null,match[4],match[5],match[6],match[1],match[2],match[3]]
                const parity = a || b
                const startSection = Number(s), endSection = Number(e || s)
                const dayOfWeek = Number(d) || Math.min(7, '一二三四五六日天七'.indexOf(d)+1)
                const selected = new Set()
                for (const part of range.split(/[,、]/)) {
                    const [first,last = first] = part.split(/[-~至到]/).map(Number)
                    if (!(first >= 1 && last <= 30 && last >= first)) continue
                    for (let i = first; i <= last; i++) {
                        if (!parity || i % 2 === (parity === '单' ? 1 : 0)) selected.add(i)
                    }
                }
                if (selected.size && startSection >= 1 && endSection >= startSection && endSection <= 16) {
                    list.push({dayOfWeek,startSection,endSection,weeks:[...selected].sort((x,y)=>x-y),location:''})
                }
            }
            if (list.length) break
        }
        return list
    }
    const results = []
    let card
    function flush() {
        if (card && card.name && card.slots.length) {
            const {rooms,...item} = card
            item.slots.forEach((s,i)=> { s.location = rooms.length === 1 ? rooms[0] : rooms[i] || '' })
            item.color = colors[results.length % colors.length]
            const same = results.find(c => c.name === item.name && c.code === item.code && c.teacher === item.teacher)
            if (same) {
                for (const s of item.slots) {
                    if (!same.slots.some(v=> JSON.stringify(v) === JSON.stringify(s))) same.slots.push(s)
                }
            } else results.push(item)
        }
        card = {name:'',teacher:'',code:'',credit:null,category:'',note:'',slots:[],rooms:[]}
    }
    flush()
    const lines = source.normalize('NFKC').replace(/[–—−]/g,'-').replace(/[》»›→]/g,'>')
        .split(/\r?\n/).map(s=>s.trim()).filter(Boolean)
    for (let i=0; i<lines.length; i++) {
        let line = lines[i]
        if (/^---/.test(line)) { flush(); continue }
        const code = line.match(codes)
        if (code) {
            if (card.name || card.slots.length || card.code) flush()
            card.code = code[0]
            line = line.replace(code[0],'')
        }
        const credit = line.match(/(\d+(?:\.\d+)?)\s*学分/)
        if (credit) { card.credit = Number(credit[1]); line = line.replace(credit[0],'') }
        line = line.replace(/(?:已选中|选中|已选|置入|正常|选课成功|教学日历|教学大纲|日历|大纲)/g,' ').trim()
        if (!line || /^(选课结果|个人课表|周课表|首页|成绩|我的|课表)$/.test(line)) continue
        const tags = line.match(/(?:基础理论必修课|专业理论必修课|必修|选修|限选|公选|专业课|考查|考试)/g)
        if (tags && card.slots.length && (tags.length > 1 || line === tags[0])) {
            card.category = [card.category,...tags].filter(Boolean).join('·')
            continue
        }
        let times = slots(line)
        if (!times.length && /周|星期/.test(line)) {
            for (let j = i+1; j <= Math.min(i+2, lines.length-1); j++) {
                if (codes.test(lines[j]) || slots(lines[j]).length || /^---/.test(lines[j])) break
                const joined = slots(lines.slice(i,j+1).join(' '))
                if (joined.length) { times = joined; i = j; break }
            }
        }
        if (times.length) { card.slots.push(...times); continue }
        line = line.replace(prefix,'').replace(/^[^a-zA-Z0-9\u3400-\u9fff]+/,'')
            .replace(/^[目日口回自89OoQ]\s+(?=[\u3400-\u9fff])/,'').replace(/\*/g,' ').trim()
        if (!line || (/周/.test(line) && /星期|节|>>/.test(line))) continue
        if (card.slots.length) {
            if (card.rooms.length < card.slots.length && !card.category) {
                card.rooms.push(line.replace(/-\s*>+\s*/g,'-').replace(/\s*>+\s*/g,' ').replace(/\s+/g,' '))
                continue
            }
            flush()
        }
        if (!card.name) card.name = line
        else card.teacher = [card.teacher,line].filter(Boolean).join(' ').replace(/\s+/g,' ')
    }
    flush()
    return JSON.stringify(results)
}
if (typeof module !== 'undefined') module.exports = parseSchedule
