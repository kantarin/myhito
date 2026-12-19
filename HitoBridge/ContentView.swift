import SwiftUI
import CoreNFC
import AVFoundation

struct ContentView: View {
    @State private var address = ""
    @State private var unsignedTransaction = ""
    @State private var signedTransaction: String?
    @State private var isScanningQR = false
    @State private var alertMessage: String?
    @State private var showAlert = false

    private var formIsValid: Bool {
        address.hasPrefix("0x") && address.count == 42 &&
        address.dropFirst(2).allSatisfy(\.isHexDigit) &&
        unsignedTransaction.hasPrefix("0x") && unsignedTransaction.count > 2 &&
        unsignedTransaction.dropFirst(2).allSatisfy(\.isHexDigit)
    }

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    Label("Hito NFC bridge", systemImage: "wave.3.right")
                        .font(.headline)
                    Text("ส่งธุรกรรม Ethereum แบบยังไม่เซ็นให้ Hito ตรวจสอบและเซ็นบนตัวเครื่อง จากนั้นสแกน QR ของธุรกรรมที่เซ็นแล้วกลับมา")
                        .font(.subheadline)
                        .foregroundStyle(.secondary)
                }

                Section("1 · เตรียมคำขอ") {
                    TextField("ที่อยู่ Ethereum ของ Hito (0x…)", text: $address)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                        .keyboardType(.asciiCapable)
                    TextField("Unsigned transaction (0x…)", text: $unsignedTransaction, axis: .vertical)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                        .font(.system(.caption, design: .monospaced))
                        .lineLimit(3...8)
                    Button {
                        sendNFC()
                    } label: {
                        Label("ส่งไปยัง Hito ผ่าน NFC", systemImage: "dot.radiowaves.left.and.right")
                            .frame(maxWidth: .infinity)
                    }
                    .disabled(!formIsValid)
                }

                Section("2 · ผลการเซ็น") {
                    if let signedTransaction {
                        Text("สแกนข้อมูลจาก QR บน Hito แล้ว ตรวจสอบธุรกรรมก่อนนำไป broadcast")
                            .font(.caption)
                            .foregroundStyle(.secondary)
                        Text(signedTransaction)
                            .font(.system(.caption, design: .monospaced))
                            .textSelection(.enabled)
                        ShareLink(item: signedTransaction) {
                            Label("แชร์ / คัดลอก signed transaction", systemImage: "square.and.arrow.up")
                        }
                    } else {
                        Text("ยังไม่มีธุรกรรมที่เซ็นแล้ว")
                            .foregroundStyle(.secondary)
                    }
                    Button {
                        isScanningQR = true
                    } label: {
                        Label("สแกน QR จาก Hito", systemImage: "qrcode.viewfinder")
                            .frame(maxWidth: .infinity)
                    }
                }

                Section {
                    Label("ต้นแบบนี้ไม่เก็บ seed phrase หรือ private key และไม่ส่งธุรกรรมขึ้นเครือข่าย", systemImage: "hand.raised.fill")
                        .font(.caption)
                        .foregroundStyle(.orange)
                    Text("ตรวจสอบเครือข่าย จำนวนเงิน และที่อยู่บนหน้าจอ Hito ทุกครั้ง ก่อนกดยืนยัน ห้ามใช้ธุรกรรมเงินจริงจนกว่าจะทดสอบกับ testnet และตรวจสอบความปลอดภัย")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                }
            }
            .navigationTitle("Hito Bridge")
            .sheet(isPresented: $isScanningQR) {
                QRScannerView { result in
                    signedTransaction = result
                    isScanningQR = false
                } onCancel: {
                    isScanningQR = false
                }
                .ignoresSafeArea()
            }
            .alert("Hito Bridge", isPresented: $showAlert) {
                Button("ตกลง", role: .cancel) { }
            } message: {
                Text(alertMessage ?? "เกิดข้อผิดพลาด")
            }
        }
    }

    private func sendNFC() {
        guard NFCNDEFReaderSession.readingAvailable else {
            showError("อุปกรณ์นี้ไม่รองรับ NFC NDEF")
            return
        }
        let payload = "eth.send:\(address):\(unsignedTransaction)"
        HitoNFCWriter.shared.begin(payload: payload) { result in
            switch result {
            case .success:
                alertMessage = "ส่งคำขอแล้ว ตรวจรายละเอียดและยืนยันบนหน้าจอ Hito เท่านั้น"
            case .failure(let error):
                alertMessage = error.localizedDescription
            }
            showAlert = true
        }
    }

    private func showError(_ message: String) {
        alertMessage = message
        showAlert = true
    }
}

final class HitoNFCWriter: NSObject, NFCNDEFReaderSessionDelegate {
    static let shared = HitoNFCWriter()
    private var session: NFCNDEFReaderSession?
    private var completion: ((Result<Void, Error>) -> Void)?
    private var request: String?

    func begin(payload: String, completion: @escaping (Result<Void, Error>) -> Void) {
        self.request = payload
        self.completion = completion
        let newSession = NFCNDEFReaderSession(delegate: self, queue: nil, invalidateAfterFirstRead: false)
        newSession.alertMessage = "ปลดล็อก Hito แล้วเปิดเมนู SEND จากนั้นแตะ iPhone บริเวณ NFC ของ Hito"
        session = newSession
        newSession.begin()
    }

    func readerSession(_ session: NFCNDEFReaderSession, didDetect tags: [NFCNDEFTag]) {
        guard tags.count == 1, let tag = tags.first, let request else {
            session.invalidate(errorMessage: "ไม่พบ Hito เพียงเครื่องเดียว กรุณาลองอีกครั้ง")
            return
        }
        session.connect(to: tag) { [weak self] error in
            guard let self else { return }
            if let error {
                session.invalidate(errorMessage: "เชื่อมต่อ NFC ไม่สำเร็จ: \(error.localizedDescription)")
                self.finish(.failure(error))
                return
            }
            tag.queryNDEFStatus { status, _, error in
                if let error {
                    session.invalidate(errorMessage: "อ่านสถานะ NDEF ไม่สำเร็จ")
                    self.finish(.failure(error))
                    return
                }
                guard status == .readWrite else {
                    let message = "Hito ไม่ได้รายงานสถานะ NDEF แบบเขียนได้ (\(status))"
                    session.invalidate(errorMessage: message)
                    self.finish(.failure(NFCBridgeError.message(message)))
                    return
                }
                let record = NFCNDEFPayload(
                    format: .nfcWellKnown,
                    type: Data([0x54]),
                    identifier: Data(),
                    payload: Data(request.utf8)
                )
                tag.writeNDEF(NFCNDEFMessage(records: [record])) { error in
                    if let error {
                        session.invalidate(errorMessage: "เขียนคำขอไม่สำเร็จ: \(error.localizedDescription)")
                        self.finish(.failure(error))
                    } else {
                        session.alertMessage = "คำขอถูกส่งแล้ว กรุณายืนยันบน Hito"
                        session.invalidate()
                        self.finish(.success(()))
                    }
                }
            }
        }
    }

    func readerSession(_ session: NFCNDEFReaderSession, didInvalidateWithError error: Error) {
        if let nfcError = error as? NFCReaderError,
           nfcError.code == .readerSessionInvalidationErrorUserCanceled { return }
        if completion != nil { finish(.failure(error)) }
    }

    private func finish(_ result: Result<Void, Error>) {
        let callback = completion
        completion = nil
        request = nil
        session = nil
        callback?(result)
    }
}

enum NFCBridgeError: LocalizedError {
    case message(String)
    var errorDescription: String? {
        if case .message(let text) = self { return text }
        return nil
    }
}

struct QRScannerView: UIViewControllerRepresentable {
    let onResult: (String) -> Void
    let onCancel: () -> Void

    func makeUIViewController(context: Context) -> QRScannerController {
        let controller = QRScannerController()
        controller.onResult = onResult
        controller.onCancel = onCancel
        return controller
    }
    func updateUIViewController(_ uiViewController: QRScannerController, context: Context) { }
}

final class QRScannerController: UIViewController, AVCaptureMetadataOutputObjectsDelegate {
    var onResult: ((String) -> Void)?
    var onCancel: (() -> Void)?
    private let captureSession = AVCaptureSession()
    private var previewLayer: AVCaptureVideoPreviewLayer?
    private var didScan = false

    override func viewDidLoad() {
        super.viewDidLoad()
        view.backgroundColor = .black
        configureCamera()
        let close = UIButton(type: .system)
        close.setTitle("ปิด", for: .normal)
        close.tintColor = .white
        close.titleLabel?.font = .boldSystemFont(ofSize: 18)
        close.addTarget(self, action: #selector(closeScanner), for: .touchUpInside)
        close.translatesAutoresizingMaskIntoConstraints = false
        view.addSubview(close)
        NSLayoutConstraint.activate([
            close.topAnchor.constraint(equalTo: view.safeAreaLayoutGuide.topAnchor, constant: 16),
            close.trailingAnchor.constraint(equalTo: view.trailingAnchor, constant: -20)
        ])
    }

    override func viewDidLayoutSubviews() {
        super.viewDidLayoutSubviews()
        previewLayer?.frame = view.bounds
    }

    private func configureCamera() {
        guard let camera = AVCaptureDevice.default(for: .video),
              let input = try? AVCaptureDeviceInput(device: camera),
              captureSession.canAddInput(input) else { return }
        captureSession.addInput(input)
        let output = AVCaptureMetadataOutput()
        guard captureSession.canAddOutput(output) else { return }
        captureSession.addOutput(output)
        output.setMetadataObjectsDelegate(self, queue: .main)
        output.metadataObjectTypes = [.qr]
        let layer = AVCaptureVideoPreviewLayer(session: captureSession)
        layer.videoGravity = .resizeAspectFill
        view.layer.insertSublayer(layer, at: 0)
        previewLayer = layer
        DispatchQueue.global(qos: .userInitiated).async { self.captureSession.startRunning() }
    }

    func metadataOutput(_ output: AVCaptureMetadataOutput, didOutput metadataObjects: [AVMetadataObject], from connection: AVCaptureConnection) {
        guard !didScan, let code = metadataObjects.first as? AVMetadataMachineReadableCodeObject,
              let value = code.stringValue else { return }
        didScan = true
        let transaction = value.trimmingCharacters(in: .whitespacesAndNewlines)
        guard transaction.hasPrefix("0x"), transaction.dropFirst(2).allSatisfy(\.isHexDigit) else {
            didScan = false
            return
        }
        captureSession.stopRunning()
        onResult?(transaction)
    }

    @objc private func closeScanner() {
        captureSession.stopRunning()
        onCancel?()
    }
}
