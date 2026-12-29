import SwiftUI
import PhotosUI
import WebKit
import UniformTypeIdentifiers

struct ImportView: View {
    @Environment(\.dismiss) private var dismiss
    @EnvironmentObject private var library: Library
    @State private var photos: [PhotosPickerItem] = []
    @State private var web = false
    @State private var pickingFile = false
    @State private var raw = ""
    @State private var parsed: [Course] = []
    @State private var included: Set<Int> = []
    @State private var busy = false
    @State private var error = ""
    @State private var newTerm = false
    @State private var name = "新学期"
    @State private var monday = SchoolDay.monday(.now)
    @State private var restored: [Semester] = []

    var body: some View {
        Form {
            Section {
                Button("从教务系统提取", systemImage: "globe") { web = true }
                PhotosPicker(selection: $photos, maxSelectionCount: 8, selectionBehavior: .ordered, matching: .images) {
                    Label("识别选课结果截图", systemImage: "photo.on.rectangle")
                }
                Button("恢复安卓或 iOS 备份", systemImage: "doc") { pickingFile = true }
            } footer: {
                Text("支持含课程名称、教师、时间和地点的选课卡片。图片在本机识别，导入前请核对。")
            }.disabled(busy)
            if busy { ProgressView("正在识别课程…") }
            if !error.isEmpty { Text(error).foregroundStyle(.red) }
            Section {
                TextEditor(text: $raw).frame(minHeight: 96, maxHeight: 190)
                    .autocorrectionDisabled().font(.callout)
                    .onChange(of: raw) { _, text in
                        if text != lastParsed { parsed = []; included = [] }
                    }
                Button("解析文字", systemImage: "text.viewfinder") { parse(raw) }.disabled(raw.trimmed.isEmpty || busy)
            } header: { Text("原始文字 · 可粘贴或修改") } footer: {
                Text("每行一项，例如\n数学建模\n可婷\n2-17周>>星期三>>3-4节\n泰达西院>>8->>210(d)\n多门课之间可单独写一行 ---")
            }
            if !parsed.isEmpty {
                Section("核对结果 · 选中 \(included.count) / \(parsed.count) 门") {
                    ForEach(parsed.indices, id: \.self) { i in
                        HStack(alignment: .top) {
                            Button {
                                if included.contains(i) { included.remove(i) } else { included.insert(i) }
                            } label: {
                                Image(systemName: included.contains(i) ? "checkmark.circle.fill" : "circle")
                                    .font(.title2)
                            }.buttonStyle(.borderless).accessibilityLabel("选择 \(parsed[i].name)")
                            NavigationLink {
                                CourseEditor(course: parsed[i]) { parsed[i] = $0 }
                            } label: {
                                VStack(alignment: .leading, spacing: 5) {
                                    Text(parsed[i].name).font(.headline)
                                    Text([parsed[i].teacher, parsed[i].code].filter { !$0.isEmpty }.joined(separator: " · "))
                                        .font(.caption).foregroundStyle(.secondary)
                                    ForEach(parsed[i].slots.indices, id: \.self) { j in
                                        let slot = parsed[i].slots[j]
                                        Text("\(slot.label)  \(slot.weekText)\n\(slot.location)").font(.subheadline)
                                    }
                                }
                            }
                        }.padding(.vertical, 3)
                    }
                }
                Section("保存到") {
                    Toggle("新建独立课表", isOn: $newTerm)
                    if newTerm {
                        TextField("学期名称", text: $name)
                        DatePicker("第 1 周周一", selection: $monday, displayedComponents: .date)
                            .onChange(of: monday) { _, date in monday = SchoolDay.monday(date) }
                    } else { Text("\(library.current.name) · \(library.current.startDate) 开学") }
                    Button("确认导入 \(included.count) 门课程") { commit() }
                        .disabled(busy || included.isEmpty || (newTerm && name.trimmed.isEmpty))
                }
            }
        }
        .navigationTitle("导入课程").navigationBarTitleDisplayMode(.inline)
        .toolbar { ToolbarItem(placement: .cancellationAction) { Button("关闭") { dismiss() } } }
        .onChange(of: photos) { _, items in if !items.isEmpty { scan(items) } }
        .sheet(isPresented: $web) {
            SchoolBrowser { text in web = false; parse(text) }
        }
        .fileImporter(isPresented: $pickingFile, allowedContentTypes: [.json]) { result in
            do {
                let url = try result.get()
                let access = url.startAccessingSecurityScopedResource()
                defer { if access { url.stopAccessingSecurityScopedResource() } }
                restored = try Backup.read(Data(contentsOf: url))
            } catch { self.error = "无法读取备份。请选择简课表导出的 JSON 文件。" }
        }
        .confirmationDialog("追加 \(restored.count) 个学期？现有课表将保留。",
                            isPresented: Binding(get: { !restored.isEmpty }, set: { if !$0 { restored = [] } }),
                            titleVisibility: .visible) {
            Button("追加课表") { library.add(restored); dismiss() }
            Button("取消", role: .cancel) { restored = [] }
        }
    }

    @State private var lastParsed = ""
    private func parse(_ text: String) {
        lastParsed = text
        raw = text
        parsed = (try? Recognition.parse(text)) ?? []
        included = Set(parsed.indices)
        error = parsed.isEmpty ? "没有解析出完整时段。请按示例检查原文中的周次、星期和节次。" : ""
    }
    private func scan(_ items: [PhotosPickerItem]) {
        busy = true
        error = ""
        Task { @MainActor in
            var blocks: [String] = []
            for item in items {
                do {
                    guard let data = try await item.loadTransferable(type: Data.self) else { continue }
                    let text = try await Task.detached(priority: .userInitiated) { try Recognition.recognize(data) }.value
                    blocks.append(text)
                } catch { continue }
            }
            busy = false
            photos = []
            if !blocks.isEmpty { parse(blocks.joined(separator: "\n---\n")) }
            if blocks.count < items.count { error = "有 \(items.count - blocks.count) 张截图未能识别，请检查原文。" }
        }
    }
    private func commit() {
        var term = newTerm ? Semester(name: name.trimmed, startDate: SchoolDay.iso(SchoolDay.monday(monday))) : library.current
        term.merge(included.sorted().map { parsed[$0] })
        if newTerm { library.add([term]) } else { library.replace(term) }
        dismiss()
    }
}

private struct WebPage: UIViewRepresentable {
    let view: WKWebView
    func makeUIView(context: Context) -> WKWebView { view }
    func updateUIView(_ uiView: WKWebView, context: Context) {}
}

struct SchoolBrowser: View {
    @Environment(\.dismiss) private var dismiss
    @AppStorage("schoolHost") private var host = ""
    @State private var address = ""
    @State private var warning = ""
    @State private var browser: WKWebView = {
        let config = WKWebViewConfiguration()
        config.websiteDataStore = .nonPersistent()
        return WKWebView(frame: .zero, configuration: config)
    }()
    let done: (String) -> Void

    var body: some View {
        NavigationStack {
            VStack {
                HStack {
                    TextField("学校教务网址", text: $address)
                        .textInputAutocapitalization(.never).autocorrectionDisabled()
                        .keyboardType(.URL).textFieldStyle(.roundedBorder).onSubmit { load() }
                    Button("打开") { load() }
                }.padding(.horizontal)
                if !warning.isEmpty { Text(warning).font(.caption).foregroundStyle(.red).padding(.horizontal) }
                if browser.url == nil && address.isEmpty {
                    Text("请使用学校官方 HTTPS 网址。登录后打开「选课结果」，再点下方按钮。")
                        .font(.footnote).foregroundStyle(.secondary).padding(.horizontal)
                }
                WebPage(view: browser)
                HStack {
                    Button("返回", systemImage: "chevron.backward") { browser.goBack() }.labelStyle(.iconOnly)
                    Spacer()
                    Button("提取当前页课程") { extract() }.buttonStyle(.borderedProminent)
                    Spacer()
                    Button("刷新", systemImage: "arrow.clockwise") { browser.reload() }.labelStyle(.iconOnly)
                }.padding(.horizontal, 24).padding(.bottom, 8)
            }
            .onAppear { address = host }
            .navigationTitle("学校教务系统").navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .cancellationAction) { Button("关闭") { dismiss() } } }
        }
    }
    private func load() {
        var text = address.trimmed
        if !text.contains("://") { text = "https://" + text }
        guard let url = URL(string: text), url.scheme?.lowercased() == "https",
              let domain = url.host, !domain.isEmpty, url.user == nil, url.password == nil else {
            warning = "请输入有效的学校 HTTPS 网址。"
            return
        }
        warning = ""
        host = "https://" + domain
        browser.load(URLRequest(url: url))
    }
    private func extract() {
        let script = #"""
        (() => {
          const cards = new Set(), pages = [];
          function visit(doc) {
            if (!doc || !doc.body) return;
            const full = doc.body.innerText.trim();
            if (full.includes("周") && /星期|周[一二三四五六日天]/.test(full)) pages.push(full);
            for (const el of doc.querySelectorAll('article,li,section,div')) {
              const text = el.innerText.trim();
              if (text.length < 16 || text.length > 1600 || !/星期|周[一二三四五六日天]/.test(text)) continue;
              if ((text.match(/[A-Za-z]{1,6}\d{5,}(?:[_-]\d+)?/g)||[]).length !== 1) continue;
              if (!Array.from(el.children).some(c=> c.innerText === text)) cards.add(text);
            }
            for (const frame of doc.querySelectorAll("iframe,frame")) {
              try { visit(frame.contentDocument); } catch(e) {}
            }
          }
          visit(document);
          const list = [...cards];
          return (list.length ? list.filter(t=>!list.some(v=>v!==t && t.includes(v))) : pages).join("\n---\n");
        })()
        """#
        browser.evaluateJavaScript(script) { value, error in
            guard error == nil, let text = value as? String, !text.trimmed.isEmpty else {
                warning = "未找到课表，请打开选课结果页，或改用课程截图。"
                return
            }
            done(text)
        }
    }
}
