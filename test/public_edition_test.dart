import 'dart:io';

import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:photo_frame/src/caption.dart';
import 'package:photo_frame/src/frame.dart';
import 'package:photo_frame/src/gear_dictionary.dart';
import 'package:photo_frame/src/logo_store.dart';
import 'package:photo_frame/src/macos/mac_frame_page.dart';
import 'package:photo_frame/src/photo_metadata.dart';
import 'package:photo_frame/src/public_edition.dart';

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();

  test('公開版のロゴ非対応モードを固定', () {
    expect(kPublicTextOnly, isTrue);
  });

  test('公開版の初回生成CSVは同梱原稿と一致し、登録行はない', () async {
    final folder = await Directory.systemTemp.createTemp('empty-gear-');
    try {
      final configuration = await GearConfiguration.load(folder);
      expect(configuration.warning, isNull);
      for (final name in ['cameras.csv', 'lenses.csv']) {
        final bundled = File('assets/config/$name').readAsStringSync();
        final generated = File('${folder.path}/$name').readAsStringSync();
        expect(generated, bundled);
        expect(
          bundled.split(RegExp(r'\r?\n')).where((line) => line.trim().isNotEmpty),
          hasLength(1),
        );
        expect(GearDictionary.parse(generated, camera: name == 'cameras.csv'),
            isEmpty);
      }
    } finally {
      await folder.delete(recursive: true);
    }
  });

  test('既存の旧形式CSVは読み込み、上書きしない', () async {
    final folder = await Directory.systemTemp.createTemp('legacy-gear-');
    try {
      const cameras =
          'exif_make,exif_model,display_name,short_name,device_type,'
          'maker_logo,model_logo,maker_logo_scale,model_logo_scale\n'
          'Example,Model,Example Camera,Example,interchangeable,,,1,1\n';
      const lenses =
          'exif_make,exif_model,display_name,short_name\n'
          'ExampleLens,Lens,Example Lens,Lens\n';
      final cameraFile = File('${folder.path}/cameras.csv');
      final lensFile = File('${folder.path}/lenses.csv');
      await cameraFile.writeAsString(cameras);
      await lensFile.writeAsString(lenses);
      final configuration = await GearConfiguration.load(folder);
      expect(configuration.warning, isNull);
      expect(configuration.dictionary.cameras, hasLength(1));
      expect(configuration.dictionary.lenses, hasLength(1));
      expect(await cameraFile.readAsString(), cameras);
      expect(await lensFile.readAsString(), lenses);
    } finally {
      await folder.delete(recursive: true);
    }
  });

  test('AndroidとmacOSの公開アプリIDを固定', () {
    final android = File('android/app/build.gradle.kts').readAsStringSync();
    final mac = File('macos/Runner/Configs/AppInfo.xcconfig')
        .readAsStringSync();
    expect(android, contains('applicationId = "net.tameha.exifmargin"'));
    expect(mac, contains('PRODUCT_BUNDLE_IDENTIFIER = net.tameha.exifmargin'));
  });

  testWidgets('EXIF Marginの表示名と公開モードのロゴ操作制限', (tester) async {
    await tester.pumpWidget(const PhotoFrameApp());
    expect(
      tester.widget<MaterialApp>(find.byType(MaterialApp)).title,
      'EXIF Margin',
    );
    expect(find.text('ロゴで表示'), kPublicTextOnly ? findsNothing : findsOneWidget);
    expect(find.text('文字サイズ'), kPublicTextOnly ? findsOneWidget : findsNothing);
  });

  testWidgets('公開版は文字だけ、個人用は従来のロゴを表示できる', (tester) async {
    await tester.runAsync(() async {
      final dir = await Directory.systemTemp.createTemp('photo-frame-public-');
      final store = LogoStore(dir);
      try {
        await File('${dir.path}/sample.svg').writeAsString(
          '<svg xmlns="http://www.w3.org/2000/svg" width="60" height="20">'
          '<rect width="60" height="20" fill="#cc2233"/></svg>',
        );
        const metadata = PhotoMetadata(
          cameraMaker: 'Camera',
          cameraModel: 'Model',
          cameraMakerLogo: 'sample.svg',
        );
        final geometry = FrameGeometry.forPhoto(600, 400);
        final textOnly = await renderCaption(metadata, geometry);
        final withStore = await renderCaption(
          metadata,
          geometry,
          logoStore: store,
        );
        expect(textOnly, isNotNull);
        expect(withStore, isNotNull);
        if (kPublicTextOnly) {
          expect(withStore, orderedEquals(textOnly!));
        } else {
          expect(withStore, isNot(orderedEquals(textOnly!)));
        }
      } finally {
        store.dispose();
        await dir.delete(recursive: true);
      }
    });
  });
}
