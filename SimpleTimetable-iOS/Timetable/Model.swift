import SwiftUI
import UserNotifications

let weekdays = ["一", "二", "三", "四", "五", "六", "日"]
let palette = [0x4665D8, 0xA94A75, 0x237B73, 0x8754BF, 0xB56539, 0x3C749E, 0x547C38, 0xAD4760]

extension Color {
    init(rgb: Int) {
        self.init(red: Double((rgb >> 16) & 255) / 255,
                  green: Double((rgb >> 8) & 255) / 255,
                  blue: Double(rgb & 255) / 255)
    }
}

extension String {
    var trimmed: String { trimmingCharacters(in: .whitespacesAndNewlines) }
}

enum SchoolDay {
    static var cal: Calendar {
        var value = Calendar(identifier: .iso8601)
        value.timeZone = .current
        return value
    }
    static func day(_ date: Date) -> Int { (cal.component(.weekday, from: date) + 5) % 7 + 1 }
    static func plus(_ days: Int, _ date: Date) -> Date {
        cal.date(byAdding: .day, value: days, to: cal.startOfDay(for: date)) ?? date
    }
    static func monday(_ date: Date) -> Date { plus(1 - day(date), date) }
    static func formatter(_ pattern: String) -> DateFormatter {
        let f = DateFormatter()
        f.locale = Locale(identifier: "en_US_POSIX")
        f.calendar = cal
        f.timeZone = .current
        f.dateFormat = pattern
        return f
    }
    static func date(_ text: String) -> Date? { formatter("yyyy-MM-dd").date(from: text) }
    static func iso(_ date: Date) -> String { formatter("yyyy-MM-dd").string(from: date) }
    static func time(_ text: String, on date: Date = .now) -> Date? {
        let parts = text.split(separator: ":")
        guard parts.count >= 2, let hours = Int(parts[0]), let minutes = Int(parts[1]),
              (0...23).contains(hours), (0...59).contains(minutes) else { return nil }
        return cal.date(bySettingHour: hours, minute: minutes, second: 0, of: date)
    }
}

struct Period: Codable, Equatable {
    var sectionIndex: Int
    var startTime: String
    var endTime: String

    static let standard: [Period] = {
        let starts = ["08:20","09:15","10:20","11:15","13:30","14:25","15:25","16:20",
                      "17:15","18:10","19:00","19:50","20:40","21:30","22:20","23:10"]
        return starts.enumerated().map { offset, start in
            let minutes = Int(start.prefix(2))! * 60 + Int(start.suffix(2))!
            let end = min(minutes + 45, 23 * 60 + 59)
            return Period(sectionIndex: offset + 1, startTime: start,
                          endTime: String(format: "%02d:%02d", end / 60, end % 60))
        }
    }()
}

struct Slot: Codable, Hashable {
    var dayOfWeek = 1
    var startSection = 1
    var endSection = 2
    var weeks = Array(1...16)
    var location = ""
    var valid: Bool {
        (1...7).contains(dayOfWeek) && (1...16).contains(startSection) &&
        endSection >= startSection && endSection <= 16 && !weeks.isEmpty &&
        weeks.allSatisfy { (1...30).contains($0) }
    }
    var label: String {
        let end = startSection == endSection ? "" : "-\(endSection)"
        return "周\(weekdays[dayOfWeek - 1]) 第\(startSection)\(end)节"
    }
    var weekText: String {
        let sorted = Set(weeks).sorted()
        guard let first = sorted.first, let last = sorted.last else { return "未选择周次" }
        if sorted.count == 1 { return "第\(first)周" }
        if sorted == Array(stride(from: first, through: last, by: 2)) {
            return "\(first)–\(last)周（\(first % 2 == 1 ? "单" : "双")）"
        }
        var groups: [ClosedRange<Int>] = []
        for n in sorted {
            if let range = groups.last, range.upperBound + 1 == n {
                groups[groups.count - 1] = range.lowerBound...n
            } else { groups.append(n...n) }
        }
        return groups.map { $0.lowerBound == $0.upperBound ? "\($0.lowerBound)" : "\($0.lowerBound)–\($0.upperBound)" }.joined(separator: "、") + "周"
    }
}

struct Course: Codable, Equatable {
    var name = ""
    var teacher = ""
    var color = palette[0]
    var credit: Double?
    var category = ""
    var code = ""
    var note = ""
    var slots = [Slot()]

    var valid: Bool { !name.trimmed.isEmpty && !slots.isEmpty && slots.allSatisfy(\.valid) }
}

struct Semester: Codable, Equatable {
    var name = "我的课表"
    var startDate = SchoolDay.iso(SchoolDay.monday(.now))
    var totalWeeks = 20
    var sectionsPerDay = 12
    var showWeekend = true
    var sectionTimes = Period.standard
    var courses: [Course] = []

    var start: Date { SchoolDay.monday(SchoolDay.date(startDate) ?? .now) }
    func week(on date: Date) -> Int {
        let days = SchoolDay.cal.dateComponents([.day], from: start, to: SchoolDay.monday(date)).day ?? 0
        return days / 7 + 1
    }
    func date(week: Int, day: Int) -> Date { SchoolDay.plus((week - 1) * 7 + day - 1, start) }
    func times(_ slot: Slot) -> String {
        "\(sectionTimes[slot.startSection-1].startTime)–\(sectionTimes[slot.endSection-1].endTime)"
    }
    func occurrences(week: Int, day: Int) -> [Lesson] {
        courses.enumerated().flatMap { index, course in
            course.slots.enumerated().compactMap { n, slot -> Lesson? in
                guard slot.dayOfWeek == day, slot.weeks.contains(week) else { return nil }
                return Lesson(index: index, number: n, course: course, slot: slot)
            }
        }.sorted { $0.slot.startSection < $1.slot.startSection }
    }
    mutating func extend() {
        for slot in courses.flatMap(\.slots) {
            totalWeeks = max(totalWeeks, slot.weeks.max() ?? 1)
            sectionsPerDay = max(sectionsPerDay, slot.endSection)
            if slot.dayOfWeek > 5 { showWeekend = true }
        }
    }
    mutating func merge(_ items: [Course]) {
        for course in items where course.valid {
            if let i = courses.firstIndex(where: {
                $0.name.trimmed == course.name.trimmed && $0.code == course.code &&
                ($0.teacher == course.teacher || $0.teacher.isEmpty || course.teacher.isEmpty)
            }) {
                for slot in course.slots where !courses[i].slots.contains(slot) { courses[i].slots.append(slot) }
                if courses[i].teacher.isEmpty { courses[i].teacher = course.teacher }
            } else { courses.append(course) }
        }
        extend()
    }
}

struct Lesson: Identifiable {
    let index: Int
    let number: Int
    let course: Course
    let slot: Slot
    var id: String { "\(index).\(number)" }
}

struct Backup: Codable {
    var schemaVersion = 1
    var exportedAt = SchoolDay.iso(.now)
    var timetables: [Semester]

    static func read(_ data: Data) throws -> [Semester] {
        let archive = try JSONDecoder().decode(Self.self, from: data)
        guard archive.schemaVersion == 1, !archive.timetables.isEmpty else { throw CocoaError(.fileReadCorruptFile) }
        return try archive.timetables.map { input in
            guard SchoolDay.date(input.startDate) != nil, (1...30).contains(input.totalWeeks),
                  (1...16).contains(input.sectionsPerDay), input.courses.allSatisfy({ c in c.slots.allSatisfy(\.valid) })
            else { throw CocoaError(.fileReadCorruptFile) }
            var result = input
            result.sectionTimes = Period.standard
            for time in input.sectionTimes where (1...16).contains(time.sectionIndex) {
                guard SchoolDay.time(time.startTime) != nil, SchoolDay.time(time.endTime) != nil else {
                    throw CocoaError(.fileReadCorruptFile)
                }
                result.sectionTimes[time.sectionIndex-1] = time
            }
            result.extend()
            result.showWeekend = input.showWeekend
            return result
        }
    }
}

@MainActor
final class Library: ObservableObject {
    @Published private(set) var tables: [Semester] = [Semester()]
    @Published private(set) var active = 0
    @Published var message: String?
    @Published var lead: Int = UserDefaults.standard.integer(forKey: "lead")
    private var reminders: Task<Void, Never>?
    private let file = URL.documentsDirectory.appending(path: "timetables.json")
    var current: Semester { tables[active] }

    init() {
        guard FileManager.default.fileExists(atPath: file.path) else { return }
        do {
            tables = try Backup.read(Data(contentsOf: file))
            active = max(0, min(UserDefaults.standard.integer(forKey: "active"), tables.count - 1))
        } catch {
            message = "课表文件读取失败，请先从文件 App 备份原文件，再恢复课表。"
        }
    }

    func data() throws -> Data {
        let encoder = JSONEncoder()
        encoder.outputFormatting = [.prettyPrinted, .sortedKeys]
        return try encoder.encode(Backup(timetables: tables))
    }

    func replace(_ value: Semester) { tables[active] = value; save() }
    func add(_ values: [Semester]) { guard !values.isEmpty else { return }; tables += values; switchTo(tables.count - 1) }
    func switchTo(_ i: Int) { active = i; save() }
    func removeCurrent() {
        guard tables.count > 1 else { return }
        let old = active
        active = 0
        tables.remove(at: old)
        save()
    }
    private func save() {
        do {
            try data().write(to: file, options: .atomic)
            UserDefaults.standard.set(active, forKey: "active")
            schedule()
        } catch { message = "保存失败，请检查可用空间。" }
    }
    func schedule() {
        reminders?.cancel()
        let interval = lead
        UserDefaults.standard.set(interval, forKey: "lead")
        let term = current
        reminders = Task {
            let center = UNUserNotificationCenter.current()
            guard !Task.isCancelled else { return }
            center.removeAllPendingNotificationRequests()
            guard interval > 0 else { return }
            do {
                guard try await center.requestAuthorization(options: [.alert, .sound]) else {
                    message = "请在系统设置中允许简课表发送通知。"
                    return
                }
                var requests: [(Date, Course, Slot)] = []
                for course in term.courses {
                    for slot in course.slots {
                        for week in slot.weeks {
                            let day = term.date(week: week, day: slot.dayOfWeek)
                            guard let time = SchoolDay.time(term.sectionTimes[slot.startSection-1].startTime, on: day) else { continue }
                            let fire = time.addingTimeInterval(-Double(interval * 60))
                            if fire > .now { requests.append((fire, course, slot)) }
                        }
                    }
                }
                for (i, item) in requests.sorted(by: { $0.0 < $1.0 }).prefix(60).enumerated() {
                    guard !Task.isCancelled else { return }
                    let (date, course, slot) = item
                    let content = UNMutableNotificationContent()
                    content.title = "\(course.name) · \(interval) 分钟后上课"
                    content.body = "\(term.times(slot))  \(slot.location)"
                    content.sound = .default
                    let parts = SchoolDay.cal.dateComponents([.year,.month,.day,.hour,.minute], from: date)
                    let trigger = UNCalendarNotificationTrigger(dateMatching: parts, repeats: false)
                    try await center.add(UNNotificationRequest(identifier: "lesson-\(i)", content: content, trigger: trigger))
                }
            } catch { if !Task.isCancelled { message = "提醒设置失败，请检查通知权限。" } }
        }
    }
}
