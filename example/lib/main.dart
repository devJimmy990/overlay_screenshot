import 'dart:async';

import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:overlay_screenshot/overlay_screenshot.dart';

void main() {
  runApp(const MyApp());
}

class MyApp extends StatelessWidget {
  const MyApp({super.key});

  @override
  Widget build(BuildContext context) {
    return MaterialApp(
      debugShowCheckedModeBanner: false,
      home: OverlayScreenshotScreen(),
    );
  }
}

class OverlayScreenshotScreen extends StatefulWidget {
  const OverlayScreenshotScreen({super.key});

  @override
  State<OverlayScreenshotScreen> createState() =>
      _OverlayScreenshotScreenState();
}

class _OverlayScreenshotScreenState extends State<OverlayScreenshotScreen> {
  final List<String> _paths = [];
  StreamSubscription<String>? _sub;
  bool _isLoading = false, _isOverlayGranted = false;

  @override
  void initState() {
    super.initState();
    checkPermission();
    // Listen for screenshot paths from Android
    _sub = OverlayScreenshot.onScreenshotTaken.listen((path) {
      setState(() => _paths.insert(0, path));
      ScaffoldMessenger.of(context).showSnackBar(
        SnackBar(content: Text("Screenshot saved! ${path.split('/').last}")),
      );
    });
  }

  void checkPermission() async {
    OverlayScreenshot.checkOverlayPermission().then(
      (isGranted) => setState(() => _isOverlayGranted = isGranted),
    );
  }

  @override
  void dispose() {
    _sub?.cancel();
    super.dispose();
  }

  Future<void> _requestOverlayPermission() async {
    setState(() => _isLoading = true);
    try {
      final isGranted = await OverlayScreenshot.requestOverlayPermission();
      setState(() {
        _isOverlayGranted = isGranted;
      });
      ScaffoldMessenger.of(context).showSnackBar(
        SnackBar(
          content: Text(
            isGranted
                ? "Overlay permission cancelled"
                : "Overlay permission requested",
          ),
        ),
      );
    } on PlatformException catch (e) {
      ScaffoldMessenger.of(
        context,
      ).showSnackBar(SnackBar(content: Text("Error: ${e.message}")));
    } finally {
      setState(() => _isLoading = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      appBar: AppBar(
        title: const Text('Overlay Screenshot Demo'),
        backgroundColor: Colors.deepPurple,
      ),
      body: Padding(
        padding: const EdgeInsets.all(16.0),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            const Text(
              "Follow these 3 steps:",
              style: TextStyle(fontSize: 18, fontWeight: FontWeight.bold),
            ),
            const SizedBox(height: 20),

            // Step 1: Overlay permission
            ElevatedButton.icon(
              icon:
                  _isLoading
                      ? const SizedBox(
                        height: 20,
                        width: 20,
                        child: CircularProgressIndicator(strokeWidth: 2),
                      )
                      : _isOverlayGranted
                      ? const Icon(Icons.check, color: Colors.green)
                      : const Icon(Icons.settings),
              label:
                  _isOverlayGranted
                      ? const Text("1. Overlay Permission is Granted")
                      : const Text("1. Request Overlay Permission"),
              onPressed:
                  _isOverlayGranted || _isLoading
                      ? null
                      : _requestOverlayPermission,
              onLongPress: _requestOverlayPermission,
            ),
            const SizedBox(height: 12),

            // Step 2: Screen capture permission (THIS IS THE FIXED VERSION)
            ElevatedButton.icon(
              icon: const Icon(Icons.screen_share),
              label: const Text("2. Grant Screen Capture Permission"),
              style: ElevatedButton.styleFrom(backgroundColor: Colors.orange),
              onPressed: () async {
                try {
                  await OverlayScreenshot.startService(
                    savePath: '/sdcard/OverlayScreenshots',
                  );
                  await OverlayScreenshot.startProjectionActivity();
                } on PlatformException catch (e) {
                  ScaffoldMessenger.of(context).showSnackBar(
                    SnackBar(content: Text("Failed: ${e.message}")),
                  );
                }
              },
            ),
            const SizedBox(height: 12),

            // Step 3: Service is already running + permission granted → button appears automatically!
            ElevatedButton.icon(
              icon: const Icon(Icons.play_circle),
              label: const Text("3. Floating Button Active!"),
              style: ElevatedButton.styleFrom(backgroundColor: Colors.green),
              onPressed: () async {
                ScaffoldMessenger.of(context).showSnackBar(
                  const SnackBar(
                    content: Text(
                      "Floating camera button is now active!\nTap it anywhere on screen to take screenshot",
                    ),
                    duration: Duration(seconds: 4),
                  ),
                );
              },
            ),
            const SizedBox(height: 20),

            ElevatedButton.icon(
              icon: const Icon(Icons.stop),
              label: const Text("Stop Service"),
              style: ElevatedButton.styleFrom(backgroundColor: Colors.red),
              onPressed: () => OverlayScreenshot.stopService(),
            ),

            const SizedBox(height: 30),
            const Text(
              "Screenshots taken:",
              style: TextStyle(fontSize: 16, fontWeight: FontWeight.bold),
            ),
            const SizedBox(height: 8),

            Expanded(
              child:
                  _paths.isEmpty
                      ? const Center(
                        child: Text(
                          "No screenshots yet.\n\nAfter step 2, a floating camera button will appear.\nTap it to capture!",
                          textAlign: TextAlign.center,
                          style: TextStyle(fontSize: 16),
                        ),
                      )
                      : ListView.builder(
                        itemCount: _paths.length,
                        itemBuilder: (context, index) {
                          return Card(
                            child: ListTile(
                              leading: const Icon(
                                Icons.image,
                                color: Colors.blue,
                              ),
                              title: Text(_paths[index].split('/').last),
                              subtitle: Text(_paths[index]),
                              trailing: const Icon(
                                Icons.check_circle,
                                color: Colors.green,
                              ),
                            ),
                          );
                        },
                      ),
            ),
          ],
        ),
      ),
    );
  }
}
