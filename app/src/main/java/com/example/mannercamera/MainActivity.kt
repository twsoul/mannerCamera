package com.example.mannercamera

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import android.content.pm.PackageManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.MediaStore
import android.util.Log
import android.widget.Toast
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.MediaStoreOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.Quality.HIGHEST
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recorder.Builder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.mannercamera.ui.theme.MannerCameraTheme

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

class MainActivity : ComponentActivity() {
    private var imageCapture: ImageCapture? = null
    private var videoCapture: VideoCapture<Recorder>? = null
    private var recording: Recording? = null // 현재 녹화 중인 세션
    // 권한 요청 런처
    // 1. 권한 요청 결과 처리기
    private val requestPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        val cameraGranted = permissions[Manifest.permission.CAMERA] ?: false
        val audioGranted = permissions[Manifest.permission.RECORD_AUDIO] ?: false

        if (cameraGranted && audioGranted) {
            // 권한 허용 시: 화면 갱신을 위해 재시작하거나 상태 변경
            recreate()
        } else {
            // 권한 거부 시: 알림 후 앱 종료
            Toast.makeText(this, "카메라와 마이크 권한이 필수입니다.", Toast.LENGTH_SHORT).show()
            finish()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // 권한 체크 실행
        checkAndRequestPermissions()

        setContent {
            MannerCameraTheme {
                // 스와이프 가능한 메인 카메라 뷰 호출
                CameraMainScreen()
            }
        }
    }

    private fun checkAndRequestPermissions() {
        val permissions = arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
        if (permissions.any { ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED }) {
            requestPermissionLauncher.launch(permissions)
        }
    }
    @Composable
    fun CameraMainScreen() {
        val context = LocalContext.current
        val pagerState = rememberPagerState(pageCount = { 2 })
        val isRecording = remember { mutableStateOf(false) } // 녹화 상태 추적

        Box(modifier = Modifier.fillMaxSize()) {
            HorizontalPager(state = pagerState, modifier = Modifier.fillMaxSize()) { page ->
                CameraEngineView(mode = page)
            }

            // Overlay에 클릭 이벤트 전달
            CameraOverlayUi(
                mode = pagerState.currentPage,
                isRecording = isRecording.value,
                onCaptureClick = {
                    if (pagerState.currentPage == 0) {
                        takePhoto(context)
                    } else {
                        captureVideo(context, isRecording)
                    }
                }
            )
        }
    }
    @Composable
    fun CameraEngineView(mode: Int) {
        val context = LocalContext.current
        val lifecycleOwner = LocalLifecycleOwner.current

        // PreviewView를 remember 하되, factory에서 직접 생성하는 것이 오류가 적습니다.
        val previewView = remember { PreviewView(context).apply {
            layoutParams = android.view.ViewGroup.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                android.view.ViewGroup.LayoutParams.MATCH_PARENT
            )
        } }

        LaunchedEffect(mode) {
            val cameraProvider = ProcessCameraProvider.getInstance(context).get()

            val preview = Preview.Builder().build().also {
                it.setSurfaceProvider(previewView.surfaceProvider)
            }

            val cameraSelector = CameraSelector.DEFAULT_BACK_CAMERA

            try {
                cameraProvider.unbindAll()
                if (mode == 0) {
                    val imgCap = ImageCapture.Builder()
                        .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
                        .build()
                    imageCapture = imgCap // 클래스 변수에 할당!
                    cameraProvider.bindToLifecycle(lifecycleOwner, cameraSelector, preview, imgCap)
                } else {
                    val recorder = Recorder.Builder()
                        .setQualitySelector(QualitySelector.from(Quality.HIGHEST))
                        .build()
                    val vidCap = VideoCapture.withOutput(recorder)
                    videoCapture = vidCap // 클래스 변수에 할당!
                    cameraProvider.bindToLifecycle(lifecycleOwner, cameraSelector, preview, vidCap)
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }

        AndroidView(
            factory = { previewView },
            modifier = Modifier.fillMaxSize()
        )
    }

    private fun triggerVibration(context: Context) {
        val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val vibratorManager = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
            vibratorManager.defaultVibrator
        } else {
            context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            vibrator.vibrate(VibrationEffect.createOneShot(50, VibrationEffect.DEFAULT_AMPLITUDE))
        } else {
            vibrator.vibrate(50) // 50ms 동안 진동
        }
    }
    @Composable
    fun CameraOverlayUi(
        mode: Int,
        isRecording: Boolean,
        onCaptureClick: () -> Unit
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            // 상단 텍스트
            Text(
                text = if (mode == 0) "무음 사진 모드" else if (isRecording) "녹화 중..." else "무음 동영상 모드",
                color = if (isRecording) Color.Red else Color.White,
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 60.dp),
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold
            )

            // 하단 컨트롤러
            Column(
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 50.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(
                    modifier = Modifier.padding(bottom = 30.dp),
                    horizontalArrangement = Arrangement.spacedBy(40.dp)
                ) {
                    Text("사진", color = if (mode == 0) Color.Yellow else Color.White)
                    Text("동영상", color = if (mode == 1) Color.Yellow else Color.White)
                }

                // 캡처 버튼 (onCaptureClick 연결)
                CaptureButton(mode = mode, isRecording = isRecording, onClick = onCaptureClick)
            }
        }
    }
    @Composable
    fun CaptureButton(mode: Int, isRecording: Boolean, onClick: () -> Unit) {
        Box(
            modifier = Modifier
                .size(80.dp)
                .border(4.dp, Color.White, CircleShape)
                .padding(if (isRecording) 20.dp else 8.dp)
                .background(
                    color = if (mode == 0) Color.White else Color.Red,
                    shape = if (isRecording) androidx.compose.foundation.shape.RoundedCornerShape(12.dp) else CircleShape
                )
                .clickable { onClick() } // 여기서 실제 촬영 함수가 호출됨
        )
    }

    private fun takePhoto(context: Context) {
        val imageCapture = imageCapture ?: return

        // 파일명 및 경로 설정 (MediaStore 사용)
        val name = "Manner_" + System.currentTimeMillis()
        val contentValues = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
            if (Build.VERSION.SDK_INT > Build.VERSION_CODES.P) {
                put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/MannerCamera")
            }
        }

        val outputOptions = ImageCapture.OutputFileOptions
            .Builder(context.contentResolver, MediaStore.Images.Media.EXTERNAL_CONTENT_URI, contentValues)
            .build()

        imageCapture.takePicture(
            /* outputFileOptions = */ outputOptions,
            /* executor = */ ContextCompat.getMainExecutor(context),
            /* imageSavedCallback = */ object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                    triggerVibration(context)
                    Toast.makeText(context, "사진 저장 완료!", Toast.LENGTH_SHORT).show()
                }
                override fun onError(exc: ImageCaptureException) {
                    Log.e("Camera", "Photo capture failed: ${exc.message}")
                }
            }
        )
    }

    private fun captureVideo(context: Context, isRecording: MutableState<Boolean>) {
        val videoCapture = videoCapture ?: return

        if (recording != null) {
            // 녹화 중이면 중지
            recording?.stop()
            recording = null
            triggerVibration(context) // (종료 알림 진동)
            isRecording.value = false
            return
        }

        // 녹화 시작
        triggerVibration(context) // (시작 알림 진동)
        val name = "MannerVideo_" + System.currentTimeMillis()
        val contentValues = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
            if (Build.VERSION.SDK_INT > Build.VERSION_CODES.P) {
                put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/MannerCamera")
            }
        }

        val mediaStoreOutputOptions = MediaStoreOutputOptions
            .Builder(context.contentResolver, MediaStore.Video.Media.EXTERNAL_CONTENT_URI)
            .setContentValues(contentValues)
            .build()

        recording = videoCapture.output
            .prepareRecording(context, mediaStoreOutputOptions)
            // .withAudioEnabled() <- 이 줄을 넣지 않아야 무음 동영상이 됩니다.
            .start(ContextCompat.getMainExecutor(context)) { recordEvent ->
                when(recordEvent) {
                    is VideoRecordEvent.Start -> isRecording.value = true
                    is VideoRecordEvent.Finalize -> {
                        if (!recordEvent.hasError()) {
                            Toast.makeText(context, "동영상 저장 완료!", Toast.LENGTH_SHORT).show()
                        }
                        isRecording.value = false
                    }
                }
            }
    }
}