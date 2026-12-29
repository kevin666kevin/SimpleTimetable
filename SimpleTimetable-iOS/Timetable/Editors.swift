import SwiftUI
import UniformTypeIdentifiers

private extension UTType {
    static var timetableCalendar: UTType { UTType(filenameExtension: "ics") ?? .plainText }
}

struct CourseEditor: View {
    @Environment(\.dismiss) private var dismiss
    @State var course: Course
    let save: (Course) -> Void

    var body: some View {
        Form {
            Section("课程") {
                TextField("课程名称", text: $course.name)
                TextField("授课教师", text: $course.teacher)
                TextField("课程代码", text: $course.code).textInputAutocapitalization(.never)
                TextField("学分", value: $course.credit, format: .number).keyboardType(.decimalPad)
                TextField("课程性质", text: $course.category)
                TextField("备注", text: $course.note, axis: .vertical)
                HStack {
                    ForEach(palette, id: \.self) { color in
                        Button {
                            course.color = color
                        } label: {
                            Circle().fill(Color(rgb: color))
                                .overlay { if (course.color & 0xffffff) == color { Image(systemName: "checkmark").foregroundStyle(.white) } }
                        }.buttonStyle(.plain).accessibilityLabel("颜色 \((palette.firstIndex(of: color) ?? 0) + 1)")
                    }
                }
            }
            ForEach(course.slots.indices, id: \.self) { i in
                Section("时段 \(i + 1)") {
                    SlotEditor(slot: $course.slots[i])
                    if course.slots.count > 1 {
                        Button("移除这个时段", role: .destructive) { course.slots.remove(at: i) }
                    }
                }
            }
            Button("添加上课时段", systemImage: "plus.circle") { course.slots.append(Slot()) }
        }
        .navigationTitle("编辑课程").navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .cancellationAction) { Button("取消") { dismiss() } }
            ToolbarItem(placement: .confirmationAction) {
                Button("保存") {
                    course.name = course.name.trimmed
                    save(course)
                    dismiss()
                }.disabled(!course.valid)
            }
        }
    }
}

struct SlotEditor: View {
    @Binding var slot: Slot
    var body: some View {
        Picker("星期", selection: $slot.dayOfWeek) {
            ForEach(1...7, id: \.self) { day in Text("周\(weekdays[day-1])").tag(day) }
        }
        Stepper("从第 \(slot.startSection) 节", value: $slot.startSection, in: 1...16)
            .onChange(of: slot.startSection) { _, start in slot.endSection = max(slot.endSection, start) }
        Stepper("到第 \(slot.endSection) 节", value: $slot.endSection, in: slot.startSection...16)
        TextField("上课地点", text: $slot.location)
        DisclosureGroup(slot.weekText) {
            HStack {
                Button("1–16 周") { slot.weeks = Array(1...16) }
                Button("单周") { slot.weeks = Array(stride(from: 1, through: 19, by: 2)) }
                Button("双周") { slot.weeks = Array(stride(from: 2, through: 20, by: 2)) }
                Button("清空") { slot.weeks = [] }
            }.buttonStyle(.borderless).font(.caption)
            LazyVGrid(columns: Array(repeating: GridItem(.flexible()), count: 6), spacing: 9) {
                ForEach(1...30, id: \.self) { n in
                    Button {
                        if slot.weeks.contains(n) { slot.weeks.removeAll { $0 == n } }
                        else { slot.weeks.append(n); slot.weeks.sort() }
                    } label: {
                        Text("\(n)").frame(maxWidth: .infinity, minHeight: 34)
                            .foregroundStyle(slot.weeks.contains(n) ? Color.white : Color.primary)
                            .background(slot.weeks.contains(n) ? Color.accentColor : Color.secondary.opacity(0.12),
                                        in: RoundedRectangle(cornerRadius: 8))
                    }.buttonStyle(.plain)
                }
            }
        }
    }
}

struct SemesterEditor: View {
    @Environment(\.dismiss) private var dismiss
    @EnvironmentObject private var library: Library
    @State var value: Semester
    let isNew: Bool
    private var validTimes: Bool {
        let times = Array(value.sectionTimes.prefix(value.sectionsPerDay))
        return times.allSatisfy { $0.startTime < $0.endTime } &&
            zip(times, times.dropFirst()).allSatisfy { $0.0.endTime <= $0.1.startTime }
    }
    private var minimumWeeks: Int { value.courses.flatMap(\.slots).flatMap(\.weeks).max() ?? 1 }
    private var minimumPeriods: Int { value.courses.flatMap(\.slots).map(\.endSection).max() ?? 1 }

    var body: some View {
        Form {
            Section {
                TextField("学期名称", text: $value.name)
                DatePicker("第 1 周周一", selection: Binding(get: { value.start }, set: {
                    value.startDate = SchoolDay.iso(SchoolDay.monday($0))
                }), displayedComponents: .date)
                Stepper("共 \(value.totalWeeks) 周", value: $value.totalWeeks, in: minimumWeeks...30)
                Stepper("每天 \(value.sectionsPerDay) 节", value: $value.sectionsPerDay, in: minimumPeriods...16)
                Toggle("显示周末", isOn: $value.showWeekend)
            } footer: {
                Text("任选开学第一周中的一天，自动对齐到周一。")
            }
            Section {
                ForEach(0..<value.sectionsPerDay, id: \.self) { i in
                    HStack {
                        Text("第 \(i+1) 节").font(.subheadline)
                        Spacer()
                        clock("开始", $value.sectionTimes[i].startTime)
                        Text("–")
                        clock("结束", $value.sectionTimes[i].endTime)
                    }
                }
            } header: { Text("作息时间") } footer: {
                if !validTimes { Text("请检查上课时间，节次应依次排列且不能重叠。").foregroundStyle(.red) }
            }
        }
        .navigationTitle(isNew ? "新建学期" : "学期与作息").navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .cancellationAction) { Button("取消") { dismiss() } }
            ToolbarItem(placement: .confirmationAction) {
                Button("保存") {
                    if isNew { library.add([value]) } else { library.replace(value) }
                    dismiss()
                }.disabled(value.name.trimmed.isEmpty || !validTimes)
            }
        }
    }

    private func clock(_ title: String, _ text: Binding<String>) -> some View {
        DatePicker(title, selection: Binding(get: { SchoolDay.time(text.wrappedValue) ?? .now }, set: {
            text.wrappedValue = SchoolDay.formatter("HH:mm").string(from: $0)
        }), displayedComponents: .hourAndMinute).labelsHidden()
    }
}

struct SettingsView: View {
    @EnvironmentObject private var library: Library
    @Binding var panel: Panel?
    @State private var deleting = false
    @State private var document: ExportFile?
    @State private var exporting = false
    @State private var kind: UTType = .json
    var body: some View {
        Form {
            Section("学期") {
                ForEach(library.tables.indices, id: \.self) { i in
                    Button {
                        library.switchTo(i)
                    } label: {
                        HStack {
                            Text(library.tables[i].name).foregroundStyle(.primary)
                            Spacer()
                            if i == library.active { Image(systemName: "checkmark") }
                        }
                    }
                }
                Button("学期与作息", systemImage: "clock") { panel = .semester(false) }
                Button("新建学期", systemImage: "plus") { panel = .semester(true) }
                if library.tables.count > 1 {
                    Button("删除当前学期", role: .destructive) { deleting = true }
                }
            }
            Section {
                Picker("上课提醒", selection: $library.lead) {
                    Text("关闭").tag(0)
                    ForEach([5, 10, 15, 30, 60], id: \.self) { n in Text("提前 \(n) 分钟").tag(n) }
                }.onChange(of: library.lead) { _, _ in library.schedule() }
            } footer: { Text("仅提醒当前课表中最近的 60 次课程。打开应用时更新。") }
            Section("数据") {
                Button("导入课程与备份", systemImage: "square.and.arrow.down") { panel = .imports }
                Button("备份全部课表", systemImage: "externaldrive") {
                    do {
                        var tables = library.tables
                        // Android stores an opaque signed ARGB Int.
                        for i in tables.indices {
                            for j in tables[i].courses.indices {
                                let rgb = tables[i].courses[j].color & 0xffffff
                                tables[i].courses[j].color = rgb - 0x1000000
                            }
                            tables[i].sectionTimes = Array(tables[i].sectionTimes.prefix(tables[i].sectionsPerDay))
                        }
                        document = ExportFile(data: try JSONEncoder().encode(Backup(timetables: tables)))
                        kind = .json
                        exporting = true
                    } catch { library.message = error.localizedDescription }
                }
                Button("导出当前学期日历", systemImage: "calendar.badge.plus") {
                    document = ExportFile(data: CalendarFile.export(library.current))
                    kind = .timetableCalendar
                    exporting = true
                }.disabled(library.current.courses.isEmpty)
            }
        }
        .navigationTitle("设置")
        .fileExporter(isPresented: $exporting, document: document, contentType: kind,
                      defaultFilename: kind == .json ? "简课表备份" : library.current.name) { result in
            if case .failure(let error) = result { library.message = error.localizedDescription }
        }
        .confirmationDialog("删除「\(library.current.name)」和它的全部课程？", isPresented: $deleting, titleVisibility: .visible) {
            Button("删除", role: .destructive) { library.removeCurrent() }
        }
    }
}

struct ExportFile: FileDocument {
    static var readableContentTypes: [UTType] { [.json, .timetableCalendar] }
    let data: Data
    init(data: Data) { self.data = data }
    init(configuration: ReadConfiguration) throws {
        guard let data = configuration.file.regularFileContents else { throw CocoaError(.fileReadCorruptFile) }
        self.data = data
    }
    func fileWrapper(configuration: WriteConfiguration) throws -> FileWrapper {
        FileWrapper(regularFileWithContents: data)
    }
}

enum CalendarFile {
    static func export(_ term: Semester) -> Data {
        func escape(_ raw: String) -> String {
            raw.replacingOccurrences(of: "\\", with: "\\\\").replacingOccurrences(of: "\r", with: "")
                .replacingOccurrences(of: "\n", with: "\\n").replacingOccurrences(of: ",", with: "\\,")
                .replacingOccurrences(of: ";", with: "\\;")
        }
        let f = SchoolDay.formatter("yyyyMMdd'T'HHmmss'Z'")
        f.timeZone = TimeZone(secondsFromGMT: 0)
        let stamp = f.string(from: .now)
        var rows = ["BEGIN:VCALENDAR","VERSION:2.0","PRODID:-//SimpleTimetable//CN"]
        for c in term.courses {
            for s in c.slots {
                for w in Set(s.weeks).sorted() {
                    let day = term.date(week: w, day: s.dayOfWeek)
                    guard let start = SchoolDay.time(term.sectionTimes[s.startSection-1].startTime, on: day),
                          let end = SchoolDay.time(term.sectionTimes[s.endSection-1].endTime, on: day) else { continue }
                    rows += ["BEGIN:VEVENT","UID:\(UUID().uuidString)@simpletimetable","DTSTAMP:\(stamp)",
                             "DTSTART:\(f.string(from: start))","DTEND:\(f.string(from: end))",
                             "SUMMARY:\(escape(c.name))","LOCATION:\(escape(s.location))",
                             "DESCRIPTION:\(escape(c.teacher))","END:VEVENT"]
                }
            }
        }
        rows.append("END:VCALENDAR")
        return Data((rows.joined(separator: "\r\n") + "\r\n").utf8)
    }
}
