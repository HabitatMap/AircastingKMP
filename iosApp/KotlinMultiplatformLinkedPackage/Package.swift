// swift-tools-version: 5.9
import PackageDescription
let package = Package(
  name: "KotlinMultiplatformLinkedPackage",
  platforms: [
    .iOS("16.0")
  ],
  products: [
    .library(
      name: "KotlinMultiplatformLinkedPackage",
      type: .none,
      targets: ["KotlinMultiplatformLinkedPackage"]
    )
  ],
  dependencies: [
    .package(
      url: "https://github.com/googlemaps/ios-maps-sdk.git",
      exact: "11.2.0"
    ),
    .package(
      url: "https://github.com/googlemaps/ios-places-sdk.git",
      exact: "11.2.0"
    ),
    .package(
      url: "https://github.com/getsentry/sentry-cocoa.git",
      exact: "9.35.0"
    )
  ],
  targets: [
    .target(
      name: "KotlinMultiplatformLinkedPackage",
      dependencies: [
        .product(
          name: "GoogleMaps",
          package: "ios-maps-sdk"
        ),
        .product(
          name: "GooglePlaces",
          package: "ios-places-sdk"
        ),
        .product(
          name: "Sentry",
          package: "sentry-cocoa"
        )
      ]
    )
  ]
)
