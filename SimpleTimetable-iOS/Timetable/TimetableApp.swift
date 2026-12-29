import SwiftUI

@main
struct TimetableApp: App {
    @StateObject private var library = Library()
    @Environment(\.scenePhase) private var phase
    var body: some Scene {
        WindowGroup {
            Home()
                .environmentObject(library)
                .tint(Color(rgb: 0x526AD9))
                .environment(\.locale, Locale(identifier: "zh_CN"))
                .onChange(of: phase) { _, value in
                    if value == .active && library.lead > 0 { library.schedule() }
                }
                .alert("简课表", isPresented: Binding(get: { library.message != nil }, set: { if !$0 { library.message = nil } })) {
                    Button("好") { library.message = nil }
                } message: { Text(library.message ?? "") }
        }
    }
}

enum Panel: Identifiable {
    case add, edit(Int), detail(Int), imports, semester(Bool)
    var id: String { String(describing: self) }
}

struct Home: View {
    @EnvironmentObject private var library: Library
    @State private var panel: Panel?
    @State private var tab = 0
    @State private var week = 1
    @State private var today = Date.now
    private var term: Semester { library.current }
    private var realWeek: Int { term.week(on: today) }
    private func resetWeek() { week = min(term.totalWeeks, max(realWeek, 1)) }

    var body: some View {
        TabView(selection: $tab) {
            NavigationStack {
                VStack(spacing: 0) {
                    weekHeader
                    if term.courses.isEmpty {
                        ContentUnavailableView {
                            Label("开始安排新学期", systemImage: "calendar.badge.plus")
                        } description: {
                            Text("先设置开学日期，再从教务系统、课程截图或安卓备份导入。")
                        } actions: {
                            Button("设置学期") { panel = .semester(false) }.buttonStyle(.bordered)
                            Button("导入课程") { panel = .imports }.buttonStyle(.borderedProminent)
                        }
                    } else {
                        WeekGrid(term: term, week: week, today: today) { panel = .detail($0) }
                    }
                }
                .navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    ToolbarItem(placement: .topBarLeading) {
                        Menu {
                            ForEach(library.tables.indices, id: \.self) { i in
                                Button(library.tables[i].name) { library.switchTo(i) }
                            }
                            Divider()
                            Button("新建学期") { panel = .semester(true) }
                            Button("编辑学期") { panel = .semester(false) }
                        } label: {
                            HStack(spacing: 5) {
                                Text(term.name).font(.headline).lineLimit(1)
                                Image(systemName: "chevron.down").font(.caption2.bold())
                            }
                        }
                    }
                    ToolbarItemGroup(placement: .topBarTrailing) {
                        Button("导入", systemImage: "square.and.arrow.down") { panel = .imports }
                        Button("添加课程", systemImage: "plus") { panel = .add }
                    }
                }
            }
            .tabItem { Label("课表", systemImage: "calendar") }.tag(0)
            NavigationStack {
                List {
                    Section(today.formatted(.dateTime.month().day().weekday(.wide))) {
                        let lessons = term.occurrences(week: realWeek, day: SchoolDay.day(today))
                        if lessons.isEmpty { Text("今天没有课程").foregroundStyle(.secondary) }
                        ForEach(lessons) { item in
                            Button { panel = .detail(item.index) } label: {
                                HStack {
                                    RoundedRectangle(cornerRadius: 3).fill(Color(rgb: item.course.color)).frame(width: 5)
                                    VStack(alignment: .leading, spacing: 5) {
                                        Text(term.times(item.slot)).font(.subheadline.monospacedDigit()).foregroundStyle(.secondary)
                                        Text(item.course.name).font(.headline)
                                        Text([item.slot.location, item.course.teacher].filter { !$0.isEmpty }.joined(separator: " · ")).font(.subheadline)
                                    }
                                }
                            }.buttonStyle(.plain)
                        }
                    }
                    Section("全部课程 · \(term.courses.count)") {
                        ForEach(term.courses.indices, id: \.self) { i in
                            Button { panel = .detail(i) } label: {
                                Label {
                                    Text(term.courses[i].name).foregroundStyle(.primary)
                                } icon: { Circle().fill(Color(rgb: term.courses[i].color)).frame(width: 12) }
                            }
                        }
                    }
                }
                .navigationTitle("今天")
                .toolbar { Button("添加", systemImage: "plus") { panel = .add } }
            }.tabItem { Label("今天", systemImage: "sun.max") }.tag(1)
            NavigationStack { SettingsView(panel: $panel) }
                .tabItem { Label("设置", systemImage: "gearshape") }.tag(2)
        }
        .onAppear { resetWeek() }
        .onReceive(NotificationCenter.default.publisher(for: UIApplication.didBecomeActiveNotification)) { _ in
            let now = Date.now
            if !SchoolDay.cal.isDate(today, inSameDayAs: now) { today = now; resetWeek() }
        }
        .onChange(of: library.active) { _, _ in resetWeek() }
        .onChange(of: term.startDate) { _, _ in resetWeek() }
        .onChange(of: term.totalWeeks) { _, limit in week = min(week, limit) }
        .sheet(item: $panel) { selected in
            NavigationStack {
                switch selected {
                case .add:
                    CourseEditor(course: Course(color: palette[term.courses.count % palette.count])) { c in
                        var copy = term
                        copy.courses.append(c)
                        copy.extend()
                        library.replace(copy)
                    }
                case .edit(let i):
                    if term.courses.indices.contains(i) {
                        CourseEditor(course: term.courses[i]) { c in
                            var copy = term
                            copy.courses[i] = c
                            copy.extend()
                            library.replace(copy)
                        }
                    }
                case .detail(let i):
                    if term.courses.indices.contains(i) { CourseDetail(index: i, panel: $panel) }
                case .imports: ImportView()
                case .semester(let isNew): SemesterEditor(value: isNew ? Semester(name: "") : term, isNew: isNew)
                }
            }
        }
    }

    private var weekHeader: some View {
        HStack {
            Button("上一周", systemImage: "chevron.left") { week -= 1 }.disabled(week <= 1).labelStyle(.iconOnly)
            Menu {
                ForEach(1...term.totalWeeks, id: \.self) { n in
                    Button("第 \(n) 周 · \(SchoolDay.iso(term.date(week: n, day: 1)))") { week = n }
                }
            } label: {
                Text("第 \(week) 周").font(.title2.bold()).foregroundStyle(.primary)
            }
            Button("下一周", systemImage: "chevron.right") { week += 1 }.disabled(week >= term.totalWeeks).labelStyle(.iconOnly)
            Spacer()
            if realWeek < 1 {
                Text("\(term.startDate) 开学").font(.caption).foregroundStyle(.secondary)
            } else if realWeek > term.totalWeeks {
                Text("学期已结束").font(.caption).foregroundStyle(.secondary)
            } else {
                Button("本周") { resetWeek() }.buttonStyle(.bordered).disabled(week == realWeek)
            }
        }.padding(.horizontal).padding(.vertical, 8)
    }
}

struct WeekGrid: View {
    let term: Semester
    let week: Int
    let today: Date
    let open: (Int) -> Void
    private let height: CGFloat = 72
    private var count: Int { term.showWeekend ? 7 : 5 }

    var body: some View {
        GeometryReader { geo in
            let width = max(42, (geo.size.width - 46) / CGFloat(count))
            ScrollView([.horizontal, .vertical]) {
                LazyVStack(spacing: 0, pinnedViews: [.sectionHeaders]) {
                    Section {
                        HStack(alignment: .top, spacing: 0) {
                            VStack(spacing: 0) {
                                ForEach(1...term.sectionsPerDay, id: \.self) { index in
                                    let period = term.sectionTimes[index-1]
                                    VStack(spacing: 2) {
                                        Text("\(index)").font(.subheadline.bold())
                                        Text(period.startTime)
                                        Text(period.endTime)
                                    }
                                    .font(.system(size: 10).monospacedDigit())
                                    .foregroundStyle(.secondary)
                                    .frame(width: 46, height: height)
                                }
                            }
                            ForEach(1...count, id: \.self) { day in
                                column(day: day, width: width)
                            }
                        }
                    } header: {
                        HStack(spacing: 0) {
                            Text("\(SchoolDay.cal.component(.month, from: term.date(week: week, day: 1)))月")
                                .font(.caption.bold()).frame(width: 46)
                            ForEach(1...count, id: \.self) { day in
                                let date = term.date(week: week, day: day)
                                let current = SchoolDay.cal.isDate(date, inSameDayAs: today)
                                VStack(spacing: 3) {
                                    Text(weekdays[day-1]).font(.caption)
                                    Text("\(SchoolDay.cal.component(.day, from: date))")
                                        .font(.subheadline.bold())
                                        .frame(width: 25, height: 25)
                                        .foregroundStyle(current ? Color.white : Color.primary)
                                        .background(current ? Color.accentColor : Color.clear, in: Circle())
                                }.frame(width: width, height: 54)
                            }
                        }.background(.regularMaterial)
                    }
                }
            }
        }
    }

    private func column(day: Int, width: CGFloat) -> some View {
        let lessons = term.occurrences(week: week, day: day)
        return ZStack(alignment: .topLeading) {
            VStack(spacing: 0) {
                ForEach(1...term.sectionsPerDay, id: \.self) { _ in
                    Rectangle().stroke(Color.secondary.opacity(0.1), lineWidth: 0.5)
                        .frame(width: width, height: height)
                }
            }
            ForEach(lessons) { item in
                let slot = item.slot
                let overlap = lessons.filter {
                    $0.slot.startSection <= slot.endSection && $0.slot.endSection >= slot.startSection
                }
                let lane = overlap.firstIndex { $0.id == item.id } ?? 0
                let laneWidth = width / CGFloat(max(1, overlap.count))
                Button { open(item.index) } label: {
                    VStack(alignment: .leading, spacing: 4) {
                        Text(item.course.name).font(.system(size: 13, weight: .semibold))
                        if !slot.location.isEmpty { Text(slot.location).font(.system(size: 11)) }
                        if !item.course.teacher.isEmpty { Text(item.course.teacher).font(.system(size: 10)).opacity(0.85) }
                    }
                    .padding(4)
                    .frame(width: max(1, laneWidth - 3), height: CGFloat(slot.endSection - slot.startSection + 1) * height - 4,
                           alignment: .topLeading)
                    .foregroundStyle(.white)
                    .background(Color(rgb: item.course.color), in: RoundedRectangle(cornerRadius: 8))
                    .clipped()
                }
                .buttonStyle(.plain)
                .offset(x: CGFloat(lane) * laneWidth + 1.5, y: CGFloat(slot.startSection - 1) * height + 2)
            }
        }
    }
}

struct CourseDetail: View {
    @EnvironmentObject private var library: Library
    let index: Int
    @Binding var panel: Panel?
    @State private var deleting = false
    var body: some View {
        let term = library.current
        if term.courses.indices.contains(index) {
            let c = term.courses[index]
            List {
                Section {
                    Label { Text(c.name).font(.title2.bold()) } icon: { Circle().fill(Color(rgb: c.color)).frame(width: 16) }
                    if !c.teacher.isEmpty { Label(c.teacher, systemImage: "person") }
                    if !c.code.isEmpty { LabeledContent("课号", value: c.code) }
                    if let credit = c.credit { LabeledContent("学分", value: credit.formatted()) }
                    if !c.category.isEmpty { Text(c.category) }
                    if !c.note.isEmpty { Text(c.note) }
                }
                Section("上课时段 · \(c.slots.count)") {
                    ForEach(c.slots.indices, id: \.self) { i in
                        let s = c.slots[i]
                        VStack(alignment: .leading, spacing: 8) {
                            Text("\(s.label)   \(term.times(s))").font(.headline)
                            Label(s.weekText, systemImage: "calendar")
                            if !s.location.isEmpty { Label(s.location, systemImage: "mappin.and.ellipse") }
                        }.padding(.vertical, 4)
                    }
                }
                Button("删除课程", role: .destructive) { deleting = true }
            }
            .navigationTitle("课程详情").navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("关闭") { panel = nil } }
                ToolbarItem(placement: .confirmationAction) { Button("编辑") { panel = .edit(index) } }
            }
            .confirmationDialog("删除这门课及全部时段？", isPresented: $deleting, titleVisibility: .visible) {
                Button("删除", role: .destructive) {
                    var copy = term
                    copy.courses.remove(at: index)
                    panel = nil
                    library.replace(copy)
                }
            }
        }
    }
}
