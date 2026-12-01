import AVFoundation
import Combine
import MediaPlayer
import UIKit

/// 全局播放器：队列、进度、锁屏信息、远程控制。
/// 所有 UI 调用都来自 SwiftUI（主线程），AVPlayer 的周期回调也派发到 main，
/// 因此这里不做 actor 隔离，避免 Swift 并发检查在 Xcode 各版本间的差异。
final class PlaybackManager: ObservableObject {
    static let shared = PlaybackManager()

    @Published private(set) var queue: [Song] = []
    @Published private(set) var index: Int = -1
    @Published private(set) var isPlaying = false
    @Published private(set) var currentTime: Double = 0
    @Published private(set) var duration: Double = 0
    @Published private(set) var lyric: [LyricLine] = []
    @Published var showPlayer = false

    private let player = AVPlayer()
    private var timeObserver: Any?

    var current: Song? {
        guard index >= 0 && index < queue.count else { return nil }
        return queue[index]
    }

    private init() {
        configureAudioSession()
        addPeriodicObserver()
        registerRemoteCommands()
        NotificationCenter.default.addObserver(
            forName: .AVPlayerItemDidPlayToEndTime,
            object: nil,
            queue: .main
        ) { [weak self] _ in
            self?.next(auto: true)
        }
    }

    // MARK: - 配置

    private func configureAudioSession() {
        let session = AVAudioSession.sharedInstance()
        try? session.setCategory(.playback, mode: .default, options: [.allowAirPlay, .allowBluetooth])
        try? session.setActive(true)
    }

    private func addPeriodicObserver() {
        let interval = CMTime(seconds: 0.25, preferredTimescale: 600)
        timeObserver = player.addPeriodicTimeObserver(forInterval: interval, queue: .main) { [weak self] time in
            guard let self else { return }
            self.currentTime = time.seconds
            if let item = self.player.currentItem {
                let d = item.duration.seconds
                if d.isFinite && d > 0 { self.duration = d }
            }
        }
    }

    private func registerRemoteCommands() {
        let center = MPRemoteCommandCenter.shared()
        center.playCommand.addTarget { [weak self] _ in
            self?.resume()
            return .success
        }
        center.pauseCommand.addTarget { [weak self] _ in
            self?.pause()
            return .success
        }
        center.nextTrackCommand.addTarget { [weak self] _ in
            self?.next(auto: false)
            return .success
        }
        center.previousTrackCommand.addTarget { [weak self] _ in
            self?.previous()
            return .success
        }
        center.changePlaybackPositionCommand.addTarget { [weak self] event in
            guard let e = event as? MPChangePlaybackPositionCommandEvent else { return .commandFailed }
            self?.seek(to: e.positionTime)
            return .success
        }
    }

    private func updateNowPlaying() {
        guard let song = current else {
            MPNowPlayingInfoCenter.default().nowPlayingInfo = nil
            return
        }
        var info: [String: Any] = [
            MPMediaItemPropertyTitle: song.name,
            MPMediaItemPropertyArtist: song.artist,
            MPMediaItemPropertyAlbumTitle: song.album,
            MPNowPlayingInfoPropertyElapsedPlaybackTime: currentTime,
            MPMediaItemPropertyPlaybackDuration: duration,
            MPNowPlayingInfoPropertyPlaybackRate: isPlaying ? 1.0 : 0.0
        ]
        if let url = song.picURL, let data = try? Data(contentsOf: url), let image = UIImage(data: data) {
            info[MPMediaItemPropertyArtwork] = MPMediaItemArtwork(boundsSize: image.size) { _ in image }
        }
        MPNowPlayingInfoCenter.default().nowPlayingInfo = info
    }

    // MARK: - 播放控制

    func play(_ song: Song, in list: [Song]) {
        queue = list.isEmpty ? [song] : list
        index = queue.firstIndex(of: song) ?? 0
        startCurrent()
    }

    func play(at position: Int) {
        guard position >= 0 && position < queue.count else { return }
        index = position
        startCurrent()
    }

    private func startCurrent() {
        guard let song = current, let url = song.streamURL else { return }
        let item = AVPlayerItem(url: url)
        player.replaceCurrentItem(with: item)
        player.play()
        isPlaying = true
        duration = Double(song.durationMS) / 1000
        currentTime = 0
        lyric = []
        updateNowPlaying()
        Task {
            guard let lines = try? await NeteaseAPI.shared.lyric(id: song.id) else { return }
            self.lyric = lines
        }
    }

    func resume() {
        guard current != nil else { return }
        player.play()
        isPlaying = true
        updateNowPlaying()
    }

    func pause() {
        player.pause()
        isPlaying = false
        updateNowPlaying()
    }

    func toggle() {
        isPlaying ? pause() : resume()
    }

    func next(auto: Bool) {
        guard !queue.isEmpty else { return }
        index = (index + 1) % queue.count
        startCurrent()
    }

    func previous() {
        guard !queue.isEmpty else { return }
        index = (index - 1 + queue.count) % queue.count
        startCurrent()
    }

    func seek(to seconds: Double) {
        let target = CMTime(seconds: max(0, seconds), preferredTimescale: 600)
        player.seek(to: target)
        currentTime = max(0, seconds)
        updateNowPlaying()
    }

    func move(from: Int, to: Int) {
        guard from != to,
              from >= 0, from < queue.count,
              to >= 0, to < queue.count else { return }
        let song = queue.remove(at: from)
        queue.insert(song, at: to)
        if index == from {
            index = to
        } else if from < index && to >= index {
            index -= 1
        } else if from > index && to <= index {
            index += 1
        }
    }

    func remove(at position: Int) {
        guard position >= 0 && position < queue.count else { return }
        queue.remove(at: position)
        if queue.isEmpty {
            player.pause()
            isPlaying = false
            index = -1
            return
        }
        if position < index {
            index -= 1
        } else if position == index {
            index = min(position, queue.count - 1)
            startCurrent()
        }
    }

    /// 当前唱到第几行歌词。
    func lyricIndex(at time: Double) -> Int? {
        guard !lyric.isEmpty else { return nil }
        var result: Int?
        for (i, line) in lyric.enumerated() where line.time <= time + 0.2 {
            result = i
        }
        return result
    }
}
