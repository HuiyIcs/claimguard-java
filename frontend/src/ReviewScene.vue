<template>
  <svg class="scene" viewBox="0 0 510 320" fill="none" aria-hidden="true">
    <defs>
      <linearGradient id="clip" x2=".85" y2="1">
        <stop stop-color="#548dff" />
        <stop offset="1" stop-color="#1248bd" />
      </linearGradient>
      <linearGradient id="lens" x2="1" y2="1">
        <stop stop-color="#fff" />
        <stop offset=".6" stop-color="#e3f8ff" />
        <stop offset="1" stop-color="#a5e8f6" />
      </linearGradient>
      <linearGradient id="edge" x1="0" y1="0" x2=".6" y2="1">
        <stop stop-color="#48e6d2" />
        <stop offset="1" stop-color="#0da89e" />
      </linearGradient>
      <filter id="shade" x="-45%" width="210%" y="-50%" height="240%">
        <feDropShadow dx="0" dy="12" stdDeviation="10" flood-color="#123e9a" flood-opacity=".25" />
      </filter>
    </defs>
    <g stroke="currentColor" opacity=".38">
      <ellipse
        cx="254"
        cy="167"
        rx="227"
        ry="93"
        transform="rotate(-18 254 167)"
        stroke-dasharray="5 7"
      />
      <circle cx="251" cy="158" r="138" opacity=".4" />
      <circle cx="251" cy="158" r="120" opacity=".3" />
    </g>
    <ellipse cx="253" cy="275" rx="151" ry="16" fill="#075eb2" opacity=".12" />
    <g filter="url(#shade)">
      <g transform="rotate(-10 235 160)">
        <rect x="148" y="49" width="180" height="215" rx="22" fill="#163f9b" />
        <rect x="143" y="43" width="180" height="215" rx="22" fill="url(#clip)" />
        <rect x="161" y="62" width="145" height="177" rx="12" fill="#f8fbff" />
        <path d="M207 52h12a14 14 0 0 1 28 0h12q8 0 8 8v13h-68V60q0-8 8-8" fill="url(#edge)" />
        <circle cx="233" cy="51" r="5" fill="#2472dd" />
        <g stroke="#a7c6f0" stroke-width="8" stroke-linecap="round">
          <path d="M216 109h65m-65 17h40m-40 27h65m-65 17h36m-36 27h63m-63 17h25" />
        </g>
        <path
          d="m179 113 7 7 14-15m-21 52 7 7 14-15m-21 52 7 7 14-15"
          stroke="#0bb39b"
          stroke-width="6"
          stroke-linecap="round"
          stroke-linejoin="round"
        />
      </g>
      <path d="m353 202 46 49" stroke="#173e91" stroke-width="30" stroke-linecap="round" />
      <path d="m356 204 41 43" stroke="url(#clip)" stroke-width="23" stroke-linecap="round" />
      <circle cx="321" cy="172" r="60" fill="#048e99" />
      <circle cx="317" cy="167" r="60" fill="url(#edge)" stroke="#abfff3" stroke-width="3" />
      <circle cx="317" cy="167" r="46" fill="url(#lens)" />
      <path
        d="m295 166 15 15 29-32"
        stroke="#1162da"
        stroke-width="10"
        stroke-linecap="round"
        stroke-linejoin="round"
      />
    </g>
    <path
      d="m92 93 4 12 12 4-12 4-4 12-4-12-12-4 12-4Zm301-38 4 13 13 4-13 4-4 13-4-13-13-4 13-4Z"
      fill="#ffb738"
    />
    <circle cx="102" cy="218" r="6" fill="#34cebd" />
    <circle cx="433" cy="153" r="7" fill="#73a9ff" />
  </svg>
</template>
