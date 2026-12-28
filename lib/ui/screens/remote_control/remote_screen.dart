// ignore_for_file: document_ignores, use_build_context_synchronously

import 'dart:async';

import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_bloc/flutter_bloc.dart';
import 'package:remote/blocs/tv_connection/tv_connection_bloc.dart';
import 'package:remote/constants/key_codes.dart';
import 'package:remote/core/models/disconnection_type.dart';
import 'package:remote/l10n/app_localizations.dart';
import 'package:remote/services/samsung/hand_gesture_service.dart';
import 'package:remote/ui/widgets/remote_controls/components/components.dart';
import 'package:remote/ui/widgets/remote_controls/tv_actions.dart';

class RemoteScreen extends StatefulWidget {
  const RemoteScreen({super.key});

  @override
  State<RemoteScreen> createState() => _RemoteScreenState();
}

class _RemoteScreenState extends State<RemoteScreen> {
  bool _keypadShown = false;

  void _toggleKeypad() => setState(() => _keypadShown = !_keypadShown);

  Future<void> _handlePower(BuildContext context) async {
    context.sendTvKey(KeyCodes.KEY_POWER);
    await Future<void>.delayed(const Duration(milliseconds: 500));
    if (!context.mounted) return;
    context.read<TvConnectionBloc>().add(const TvDisconnectRequested());
    Navigator.of(context).pop();
  }

  void _keyEnter(BuildContext context) {
    context.sendTvKey(KeyCodes.KEY_ENTER);
  }

  void _volUp(BuildContext context) {
    context.sendTvKey(KeyCodes.KEY_VOLUP);
  }

  void _volDown(BuildContext context) {
    context.sendTvKey(KeyCodes.KEY_VOLDOWN);
  }

  void _mute(BuildContext context) {
    context.sendTvKey(KeyCodes.KEY_MUTE);
  }

  void _swipeLeft(BuildContext context) {
    context.sendTvKey(KeyCodes.KEY_LEFT);
  }

  void _swipeRight(BuildContext context) {
    context.sendTvKey(KeyCodes.KEY_RIGHT);
  }


  final HandGestureService _gestureService = HandGestureService();
  StreamSubscription<HandGestureEvent>? _gestureSub;
  bool _airGesturesEnabled = false;
  String? _lastGestureLabel;
  Timer? _hudTimer;


  Future<void> _toggleAirGestures() async {
  if (_airGesturesEnabled) {
    await _gestureSub?.cancel();
    await _gestureService.stopDetection();
    setState(() {
      _airGesturesEnabled = false;
      _lastGestureLabel = null;
    });
    return;
  }

  final started = await _gestureService.startDetection();
  if (!started) {
    if (mounted) {
      ScaffoldMessenger.of(context).showSnackBar(
        const SnackBar(content: Text('Camera permission is required for Air Gestures')),
      );
    }
    return;
  }

  _gestureSub = _gestureService.events.listen(_handleHandGesture);
  setState(() => _airGesturesEnabled = true);
}

// Future<void> _volUp(BuildContext context) async{
//   context.sendTvKey(KeyCodes.KEY_VOLUP);
//   await Future<void>.delayed(const Duration(milliseconds: 500));
//     if (!context.mounted) return;
//     context.read<TvConnectionBloc>().add(const TvDisconnectRequested());
//     Navigator.of(context).pop();
// }
// Future<void> _volDown(BuildContext context) async{
//   context.sendTvKey(KeyCodes.KEY_VOLDOWN);
//   await Future<void>.delayed(const Duration(milliseconds: 500));
// }
// Future<void> _mute(BuildContext context) async{
//   context.sendTvKey(KeyCodes.KEY_MUTE);
//       if (!context.mounted) return;
// }
// Future<void> _swipeLeft(BuildContext context) async{
//   context.sendTvKey(KeyCodes.KEY_LEFT);
//       context.read<TvConnectionBloc>().add(const TvDisconnectRequested());
// }
// Future<void> _swipeRight(BuildContext context) async{
//   context.sendTvKey(KeyCodes.KEY_RIGHT);
//       Navigator.of(context).pop();
// }
  Future<void> _handleHandGesture(HandGestureEvent event) async {
    await HapticFeedback.mediumImpact();
    var label = event.gesture;

    switch (event.gesture) {
      case 'Thumb_Up':
        label = '👍 Volume Up';
        _volUp(context);
      case 'Thumb_Down':
        label = '👎 Volume Down';
        _volDown(context);
      case 'Closed_Fist':
        label = '✊ Mute';
        _mute(context);
      case 'Victory':
        label = '✌️ Okay';
        _keyEnter(context);
      case 'Open_Palm':
      case 'ILoveYou':
        label = '🖐️ Power OFF';
        await _handlePower(context);
      case 'Swipe_Left':
        label = '👈 Left';
        _swipeLeft(context);
      case 'Swipe_Right':
        label = '👉 Right';
        _swipeRight(context);
      default:
        return;
    }

    if (!mounted) return;
    setState(() => _lastGestureLabel = label);
    _hudTimer?.cancel();
    _hudTimer = Timer(const Duration(milliseconds: 1200), () {
      if (mounted) setState(() => _lastGestureLabel = null);
    });
  }

  @override
  Future<void> dispose() async {
    _hudTimer?.cancel();
    await _gestureSub?.cancel();
    await _gestureService.stopDetection();
    super.dispose();
  }



  @override
  Widget build(BuildContext context) {
    return BlocListener<TvConnectionBloc, TvConnectionState>(
      listenWhen: (p, n) => p.status != n.status,
      listener: (context, state) {
        final l = AppLocalizations.of(context);
        final messenger = ScaffoldMessenger.of(context);
        switch (state.status) {
          case TvConnectionStatus.error:
            messenger.showSnackBar(
              SnackBar(
                content: Text(state.errorMessage ?? l.connectionError),
                backgroundColor: Colors.red,
              ),
            );
          case TvConnectionStatus.disconnected:
            if (state.disconnectionType != DisconnectionType.userInitiated) {
              messenger.showSnackBar(
                SnackBar(
                  content: Text(
                    l.disconnectedReason(
                      state.disconnectionType?.displayName ?? l.unknown,
                    ),
                  ),
                  backgroundColor: Colors.orange,
                ),
              );
            }
            if (Navigator.of(context).canPop()) {
              Navigator.of(context).pop();
            }
          case _:
            break;
        }
      },
      child: Scaffold(
        appBar: AppBar(
          title: BlocBuilder<TvConnectionBloc, TvConnectionState>(
            builder: (context, state) => Text(
              state.device?.displayName ?? AppLocalizations.of(context).remote,
              overflow: TextOverflow.ellipsis,
            ),
          ),
          actions: [
            IconButton(
              icon: Icon(
                _airGesturesEnabled ? Icons.back_hand : Icons.back_hand_outlined,
                color: _airGesturesEnabled ? Colors.greenAccent : null,
              ),
              tooltip: 'Air Gestures',
              onPressed: _toggleAirGestures,
            ),

            IconButton(
              icon: const Icon(Icons.refresh),
              tooltip: AppLocalizations.of(context).reconnect,
              onPressed: () {
                final device = context.read<TvConnectionBloc>().state.device;
                if (device != null) {
                  context.read<TvConnectionBloc>().add(
                    TvConnectRequested(device),
                  );
                }
              },
            ),
          ],
        ),
               body: SafeArea(
          child: Stack(
            children: [
              Padding(
                padding: const EdgeInsets.symmetric(horizontal: 20, vertical: 20),
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.stretch,
                  children: [
                    PrimaryKeys(
                      onPower: () => _handlePower(context),
                      onToggleKeypad: _toggleKeypad,
                      onEnter: () => _keyEnter(context),
                      keypadShown: _keypadShown,
                    ),
                    const SizedBox(height: 50),
                    if (_keypadShown) const NumPad() else const DirectionKeys(),
                    const SizedBox(height: 50),
                    const ColorKeys(),
                    const SizedBox(height: 50),
                    const VolumeChannelControls(),
                    const SizedBox(height: 50),
                    const MediaControls(),
                  ],
                ),
              ),

              // Floating Air-Gesture Status Pill (top center)
              if (_airGesturesEnabled)
                Positioned(
                  top: 6,
                  left: 20,
                  right: 72,
                  child: Container(
                    padding: const EdgeInsets.symmetric(horizontal: 14, vertical: 8),
                    decoration: BoxDecoration(
                      color: Colors.black87,
                      borderRadius: BorderRadius.circular(24),
                      border: Border.all(color: Colors.greenAccent, width: 1.5),
                    ),
                    child: Row(
                      mainAxisSize: MainAxisSize.min,
                      children: [
                        const Icon(Icons.videocam, color: Colors.greenAccent, size: 18),
                        const SizedBox(width: 8),
                        Flexible(
                          child: Text(
                            _lastGestureLabel ?? 'Air Gestures Active...',
                            overflow: TextOverflow.ellipsis,
                            style: const TextStyle(
                              color: Colors.white,
                              fontWeight: FontWeight.w600,
                            ),
                          ),
                        ),
                      ],
                    ),
                  ),
                ),

              // Floating Air-Gesture Toggle Button (top right)
              Positioned(
                top: 4,
                right: 16,
                child: FloatingActionButton.small(
                  heroTag: 'air_gestures_btn',
                  backgroundColor: _airGesturesEnabled ? Colors.greenAccent : Colors.grey[850],
                  foregroundColor: _airGesturesEnabled ? Colors.black : Colors.white,
                  onPressed: _toggleAirGestures,
                  child: Icon(
                    _airGesturesEnabled ? Icons.back_hand : Icons.back_hand_outlined,
                  ),
                ),
              ),
            ],
          ),
        ),
      ),
    );
  }
}
