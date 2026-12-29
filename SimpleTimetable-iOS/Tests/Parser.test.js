const assert = require('node:assert/strict')
const test = require('node:test')
const parse = text => JSON.parse(require('../Timetable/Parser.js')(text))
const math = `K100703730_01 选中 正常 3学分
数学建模
可婷*
2-17周>>星期三>>3-4节
3-18周单周>>星期四>>3-4节
泰达西院>>8->>210(d)
泰达西院>>8->>310(d)
日历 大纲 限选 专业课 考查`
const os = `K100320635_03
置入 正常 3.5学分
操作系统
赵宇* 吴江红
1-14周>>星期二>>1-2节
1-14周>>星期三>>10-11节
泰达西院>>8->>311(d)
泰达西院>>8->>210(d)
日历 大纲 必修 专业课`
test('two selection cards and room ordering', () => {
    const items = parse(os+'\n---\n'+math)
    assert.deepEqual(items.map(x=>x.name), ['操作系统','数学建模'])
    assert.equal(items[0].credit, 3.5)
    assert.equal(items[0].teacher, '赵宇 吴江红')
    assert.deepEqual(items[0].slots.map(x=>[x.dayOfWeek,x.startSection,x.endSection]),[[2,1,2],[3,10,11]])
    assert.equal(items[1].teacher,'可婷')
    assert.equal(items[1].code,'K100703730_01')
    assert.equal(items[1].category,'限选·专业课·考查')
    assert.equal(items[1].slots.length,2)
    assert.deepEqual(items[1].slots[0], {dayOfWeek:3, startSection:3,endSection:4,weeks:Array.from({length:16},(_,i)=>i+2),location:'泰达西院 8-210(d)'})
    assert.deepEqual(items[1].slots[1], {dayOfWeek:4,startSection:3,endSection:4,weeks:[3,5,7,9,11,13,15,17],location:'泰达西院 8-310(d)'})
})
test('adjacent practical course with identical selection badge stays separate', ()=>{
    const items = parse(math+'\nK100123456_01选中正常1学分\n智能实训\n王老师\n19-20周>>星期三>>9\n西院实训-智能001')
    assert.equal(items.length,2)
    assert.equal(items[0].slots.length,2)
    assert.equal(items[1].slots[0].startSection,9)
})
test('repeated image', ()=>assert.equal(parse(math+'\n---\n'+math)[0].slots.length,2))
test('different codes', ()=>assert.equal(parse(math+'\n'+math.replace('_01','_02')).length,2))
test('wrapped time', ()=>assert.equal(parse('网络\n陈老师\n1-12周\n星期二\n3-4节\nA301')[0].slots[0].dayOfWeek,2))
test('weekday first, even weeks', ()=>assert.deepEqual(parse('网络\n周一 第3-4节 1-6周(双)\nA301')[0].slots[0].weeks,[2,4,6]))
test('reject unknown times', ()=>assert.deepEqual(parse('英语\n王老师\n未排课'),[]))
test('reject invalid period', ()=>assert.deepEqual(parse('英语\n王老师\n1-16周>>星期三>>19-20节'),[]))
test('single classroom for all slots', ()=>assert.equal(parse('英语\n张老师\n1-8周>>星期一>>1-2节\n1-8周>>星期五>>3-4节\nA301')[0].slots[1].location,'A301'))
test('separate week ranges', ()=>assert.deepEqual(parse('物理\n1-3、5-6周>>星期二>>5-6节')[0].slots[0].weeks,[1,2,3,5,6]))
