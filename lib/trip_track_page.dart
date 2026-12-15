import 'dart:async';
import 'dart:math' as math;

// ignore: deprecated_member_use
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';

import 'telemetry_bridge.dart';

class TripTrackScreen extends StatefulWidget {
  const TripTrackScreen({super.key, required this.tripId});

  final String tripId;

  @override
  State<TripTrackScreen> createState() => _TripTrackScreenState();
}

class _TripTrackScreenState extends State<TripTrackScreen> {
  final _bridge = TelemetryBridge();
  final List<TimelineEntry?> _starts = [null];
  TripTimelinePage? _page;
  int _index = 0;
  bool _loading = false;
  String? _error;

  @override
  void initState() {
    super.initState();
    unawaited(_load(0, null));
  }

  Future<void> _load(int index, TimelineEntry? after) async {
    if (_loading) return;
    setState(() {
      _loading = true;
      _error = null;
    });
    try {
      final page = await _bridge.getTripTimeline(
        widget.tripId,
        after: after,
        gpsOnly: true,
      );
      if (!mounted) return;
      setState(() {
        if (index >= _starts.length) {
          _starts.add(after);
        } else {
          _starts[index] = after;
          _starts.removeRange(index + 1, _starts.length);
        }
        _page = page;
        _index = index;
      });
    } on PlatformException catch (error) {
      if (mounted)
        setState(
          () => _error = '${error.code}: ${error.message ?? 'Track failed'}',
        );
    } on Object catch (error) {
      if (mounted) setState(() => _error = error.toString());
    } finally {
      if (mounted) setState(() => _loading = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    final page = _page;
    return Scaffold(
      appBar: AppBar(title: const Text('Offline GPS trace')),
      body: ListView(
        padding: const EdgeInsets.all(16),
        children: [
          const Text(
            'Recorded positions only, without map tiles. Each page is scaled independently; '
            'points are not connected across missing data. Raw GPS positions can be inaccurate.',
          ),
          if (_error != null)
            Text(
              _error!,
              style: TextStyle(color: Theme.of(context).colorScheme.error),
            ),
          if (_loading) const LinearProgressIndicator(),
          if (page != null) ...[
            Row(
              children: [
                TextButton(
                  onPressed: _loading || _index == 0
                      ? null
                      : () => unawaited(_load(_index - 1, _starts[_index - 1])),
                  child: const Text('Previous'),
                ),
                Expanded(child: Center(child: Text('Page ${_index + 1}'))),
                TextButton(
                  onPressed: _loading || !page.hasMore || page.rows.isEmpty
                      ? null
                      : () => unawaited(_load(_index + 1, page.rows.last)),
                  child: const Text('Next'),
                ),
              ],
            ),
            _TrackPlot(rows: page.rows),
          ],
        ],
      ),
    );
  }
}

class _TrackPlot extends StatelessWidget {
  const _TrackPlot({required this.rows});
  final List<TimelineEntry> rows;

  @override
  Widget build(BuildContext context) {
    final valid = rows.where((row) {
      final lat = row.latitude, lon = row.longitude;
      return lat != null &&
          lat.isFinite &&
          lat >= -90 &&
          lat <= 90 &&
          lon != null &&
          lon.isFinite &&
          lon >= -180 &&
          lon <= 180;
    }).toList();
    if (valid.isEmpty)
      return const Text('No valid GPS positions on this page.');
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Text(
          '${valid.length} coordinates in range · ${rows.length - valid.length} invalid coordinates',
        ),
        const Text(
          'North is up. No background map or distance scale is shown.',
        ),
        Semantics(
          label: 'GPS trace: ${valid.length} recorded positions',
          child: SizedBox(
            width: double.infinity,
            height: 300,
            child: CustomPaint(
              painter: _TrackPainter(
                valid,
                Theme.of(context).colorScheme.primary,
              ),
            ),
          ),
        ),
      ],
    );
  }
}

class _TrackPainter extends CustomPainter {
  const _TrackPainter(this.rows, this.color);
  final List<TimelineEntry> rows;
  final Color color;

  @override
  void paint(Canvas canvas, Size size) {
    final referenceLat = rows.first.latitude!;
    final referenceLon = rows.first.longitude!;
    final longitudeScale = math.cos(referenceLat * math.pi / 180);
    final points = rows.map((row) {
      final longitudeDelta =
          ((row.longitude! - referenceLon + 540) % 360) - 180;
      return Offset(
        longitudeDelta * longitudeScale,
        row.latitude! - referenceLat,
      );
    }).toList();
    final minX = points.map((point) => point.dx).reduce(math.min);
    final maxX = points.map((point) => point.dx).reduce(math.max);
    final minY = points.map((point) => point.dy).reduce(math.min);
    final maxY = points.map((point) => point.dy).reduce(math.max);
    final scale = math.min(
      math.max(0, size.width - 20) / math.max(maxX - minX, 0.000000001),
      math.max(0, size.height - 20) / math.max(maxY - minY, 0.000000001),
    );
    final centerX = (minX + maxX) / 2;
    final centerY = (minY + maxY) / 2;
    final paint = Paint()..color = color;
    for (final point in points) {
      canvas.drawCircle(
        Offset(
          size.width / 2 + (point.dx - centerX) * scale,
          size.height / 2 - (point.dy - centerY) * scale,
        ),
        3,
        paint,
      );
    }
  }

  @override
  bool shouldRepaint(covariant _TrackPainter oldDelegate) =>
      oldDelegate.rows != rows || oldDelegate.color != color;
}
