<template>
  <svg class="scene" viewBox="0 0 510 320" fill="none" aria-hidden="true">
    <defs>
      <linearGradient id="back" x2="1" y2="1">
        <stop stop-color="#317ce9" />
        <stop offset="1" stop-color="#143d9f" />
      </linearGradient>
      <linearGradient id="front" x1=".1" x2=".85" y2=".95">
        <stop stop-color="#60e5ce" />
        <stop offset=".55" stop-color="#16bcaf" />
        <stop offset="1" stop-color="#00988d" />
      </linearGradient>
      <linearGradient id="paper" x2=".65" y2=".95">
        <stop stop-color="#fff" />
        <stop offset="1" stop-color="#d1e6ff" />
      </linearGradient>
      <linearGradient id="coin" x1="0" y1=".2" x2=".95" y2=".6">
        <stop stop-color="#fff0ac" />
        <stop offset="1" stop-color="#ffb640" />
      </linearGradient>
      <filter id="shadow" x="-45%" width="210%" y="-50%" height="240%">
        <feDropShadow dx="0" dy="13" stdDeviation="10" flood-color="#0d388b" flood-opacity=".21" />
      </filter>
    </defs>
    <g stroke="currentColor" opacity=".42">
      <ellipse
        cx="257"
        cy="165"
        rx="232"
        ry="94"
        transform="rotate(-21 257 165)"
        stroke-dasharray="5 7"
      />
      <circle cx="252" cy="160" r="143" opacity=".32" />
      <circle cx="252" cy="160" r="121" opacity=".32" />
    </g>
    <ellipse cx="248" cy="272" rx="146" ry="17" fill="#075eb2" opacity=".12" />
    <g filter="url(#shadow)">
      <path
        d="M121 110q0-15 15-15h65l18 22h134q13 0 13 14l-4 128-226 5z"
        fill="url(#back)"
        transform="rotate(-6 241 177)"
      />
      <g transform="rotate(-14 214 153)">
        <rect x="167" y="61" width="133" height="166" rx="13" fill="#afcdff" />
        <rect x="162" y="58" width="133" height="166" rx="13" fill="url(#paper)" />
      </g>
      <g transform="rotate(10 277 128)">
        <rect x="212" y="34" width="132" height="173" rx="13" fill="#acc9ff" />
        <rect x="208" y="30" width="132" height="173" rx="13" fill="url(#paper)" />
        <rect x="226" y="48" width="34" height="34" rx="10" fill="#2976eb" />
        <path d="m237 58 6 7 6-7m-6 7v9m-6-6h12" stroke="#fff" stroke-width="3" stroke-linecap="round" />
        <path
          d="M274 56h43m-43 14h29M230 99h87m-87 15h62m-62 15h87"
          stroke="#adcaef"
          stroke-width="7"
          stroke-linecap="round"
        />
      </g>
      <path d="m130 169 245-25q14-1 11 12l-22 94q-2 13-15 14l-196 18q-15 1-16-12z" fill="#007b87" />
      <path
        d="m129 163 245-25q14-1 11 12l-22 94q-2 13-15 14l-196 18q-15 1-16-12z"
        fill="url(#front)"
        stroke="#93f5df"
        stroke-width="2"
      />
      <path d="m159 188 55-6m-53 18 32-3" stroke="#b6fff0" stroke-width="6" stroke-linecap="round" />
      <g transform="translate(348 213) rotate(9)">
        <path
          d="M0-55 47-39V-4Q47 35 0 57Q-47 35-47-4V-39Z"
          fill="#1353b7"
          stroke="#c8f6ff"
          stroke-width="5"
        />
        <path d="M0-51 43-36V-4Q43 33 0 53Z" fill="#2875ee" />
        <path
          d="m-19-5 14 14 26-29"
          stroke="#fff"
          stroke-width="9"
          stroke-linecap="round"
          stroke-linejoin="round"
        />
      </g>
      <g transform="translate(118 224) rotate(-20)">
        <ellipse rx="33" ry="37" cx="6" cy="5" fill="#df821e" />
        <ellipse rx="33" ry="37" fill="url(#coin)" stroke="#fff1ac" stroke-width="3" />
        <path
          d="m-13-15 13 15 13-15M0 0v18m-12-15h24m-24 8h24"
          stroke="#df8624"
          stroke-width="5"
          stroke-linecap="round"
        />
      </g>
    </g>
    <path
      d="m108 46 4 12 12 4-12 4-4 12-4-12-12-4 12-4Zm302 45 4 13 13 4-13 4-4 13-4-13-13-4 13-4Z"
      fill="#ffc45d"
    />
    <circle cx="65" cy="160" r="6" fill="#59d9cd" />
    <circle cx="396" cy="58" r="7" fill="#73a9ff" />
  </svg>
</template>
