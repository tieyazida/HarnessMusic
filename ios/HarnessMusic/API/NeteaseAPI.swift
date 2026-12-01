import Foundation

enum APIError: LocalizedError {
    case badURL
    case badResponse(Int)
    case decode

    var errorDescription: String? {
        switch self {
        case .badURL: return "地址无效"
        case .badResponse(let code): return "服务器返回 \(code)"
        case .decode: return "数据解析失败"
        }
    }
}

/// 网易云公开接口封装。全部走 https，无需登录即可搜索与播放。
final class NeteaseAPI {
    static let shared = NeteaseAPI()

    private let session: URLSession

    private init() {
        let cfg = URLSessionConfiguration.default
        cfg.timeoutIntervalForRequest = 15
        cfg.timeoutIntervalForResource = 30
        cfg.httpAdditionalHeaders = [
            "User-Agent": "Mozilla/5.0 (iPhone; CPU iPhone OS 17_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Mobile/15E148",
            "Referer": "https://music.163.com/",
            "Cookie": "appver=8.9.70; os=ios"
        ]
        session = URLSession(configuration: cfg)
    }

    // MARK: - 底层

    private func get(_ url: URL) async throws -> [String: Any] {
        let (data, response) = try await session.data(from: url)
        guard let http = response as? HTTPURLResponse else { throw APIError.badResponse(0) }
        guard (200..<300).contains(http.statusCode) else { throw APIError.badResponse(http.statusCode) }
        guard let obj = try JSONSerialization.jsonObject(with: data) as? [String: Any] else {
            throw APIError.decode
        }
        return obj
    }

    private func makeSong(_ dict: [String: Any]) -> Song? {
        guard let id = dict["id"] as? Int else { return nil }
        let name = dict["name"] as? String ?? "未知歌曲"

        var artist = "未知歌手"
        if let artists = dict["artists"] as? [[String: Any]], !artists.isEmpty {
            let names = artists.compactMap { $0["name"] as? String }
            if !names.isEmpty { artist = names.joined(separator: " / ") }
        }

        var album = ""
        var pic: URL?
        if let albumDict = dict["album"] as? [String: Any] {
            album = albumDict["name"] as? String ?? ""
            if let s = albumDict["picUrl"] as? String { pic = URL(string: s) }
        }
        if pic == nil, let artists = dict["artists"] as? [[String: Any]],
           let first = artists.first, let s = first["img1v1Url"] as? String,
           !s.contains("5639395138885805") {
            pic = URL(string: s)
        }

        let duration = dict["duration"] as? Int ?? (dict["dt"] as? Int ?? 0)
        return Song(id: id, name: name, artist: artist, album: album, picURL: pic, durationMS: duration)
    }

    // MARK: - 搜索

    func search(keyword: String, limit: Int = 30) async throws -> [Song] {
        var comp = URLComponents(string: "https://music.163.com/api/search/get")!
        comp.queryItems = [
            URLQueryItem(name: "s", value: keyword),
            URLQueryItem(name: "type", value: "1"),
            URLQueryItem(name: "limit", value: String(limit)),
            URLQueryItem(name: "offset", value: "0")
        ]
        guard let url = comp.url else { throw APIError.badURL }
        let root = try await get(url)
        guard let result = root["result"] as? [String: Any],
              let songs = result["songs"] as? [[String: Any]] else {
            return []
        }
        return songs.compactMap { makeSong($0) }
    }

    // MARK: - 歌曲详情（补全封面）

    func songDetail(ids: [Int]) async throws -> [Song] {
        guard !ids.isEmpty else { return [] }
        let list = ids.map(String.init).joined(separator: ",")
        var comp = URLComponents(string: "https://music.163.com/api/song/detail")!
        comp.queryItems = [URLQueryItem(name: "ids", value: "[\(list)]")]
        guard let url = comp.url else { throw APIError.badURL }
        let root = try await get(url)
        guard let songs = root["songs"] as? [[String: Any]] else { return [] }
        return songs.compactMap { makeSong($0) }
    }

    // MARK: - 歌单

    func playlist(id: Int) async throws -> (name: String, songs: [Song]) {
        var comp = URLComponents(string: "https://music.163.com/api/v6/playlist/detail")!
        comp.queryItems = [URLQueryItem(name: "id", value: String(id))]
        guard let url = comp.url else { throw APIError.badURL }
        let root = try await get(url)
        guard let pl = root["playlist"] as? [String: Any] else { return ("歌单", []) }
        let name = pl["name"] as? String ?? "歌单"
        let tracks = (pl["tracks"] as? [[String: Any]] ?? []).compactMap { makeSong($0) }
        return (name, tracks)
    }

    // MARK: - 歌词

    func lyric(id: Int) async throws -> [LyricLine] {
        var comp = URLComponents(string: "https://music.163.com/api/song/lyric")!
        comp.queryItems = [
            URLQueryItem(name: "id", value: String(id)),
            URLQueryItem(name: "lv", value: "1"),
            URLQueryItem(name: "kv", value: "1"),
            URLQueryItem(name: "tv", value: "-1")
        ]
        guard let url = comp.url else { throw APIError.badURL }
        let root = try await get(url)
        guard let lrc = root["lrc"] as? [String: Any],
              let text = lrc["lyric"] as? String else { return [] }
        return LyricParser.parse(text)
    }
}

/// 把 "[00:12.34]歌词" 解析成带时间轴的行。
enum LyricParser {
    private static let pattern = try! NSRegularExpression(pattern: "\\[(\\d{1,2}):(\\d{1,2})(?:[.:](\\d{1,3}))?\\]")

    static func parse(_ raw: String) -> [LyricLine] {
        var lines: [LyricLine] = []
        for row in raw.split(separator: "\n") {
            let str = String(row)
            let range = NSRange(str.startIndex..., in: str)
            let matches = pattern.matches(in: str, range: range)
            guard let last = matches.last, let textRange = Range(last.range, in: str) else { continue }
            let content = String(str[textRange.upperBound...]).trimmingCharacters(in: .whitespaces)
            if content.isEmpty { continue }
            let m = matches[0]
            let minute = Int((str as NSString).substring(with: m.range(at: 1))) ?? 0
            let second = Int((str as NSString).substring(with: m.range(at: 2))) ?? 0
            var millis = 0
            if m.range(at: 3).location != NSNotFound {
                let frac = (str as NSString).substring(with: m.range(at: 3))
                millis = Int(frac).map { frac.count == 1 ? $0 * 100 : (frac.count == 2 ? $0 * 10 : $0) } ?? 0
            }
            lines.append(LyricLine(time: TimeInterval(minute * 60 + second) + TimeInterval(millis) / 1000, text: content))
        }
        return lines.sorted { $0.time < $1.time }
    }
}
