// SeeMyPhone - Dashboard Core JavaScript

let activeDeviceId = null;
let map = null;
let deviceMarker = null;
let pathLine = null;
let ws = null;
let isRinging = false;
let statusCheckerInterval = null;
let lastPingTime = null;
let locationHistory = [];

const API_BASE = window.location.origin;

// DOM Elements
const loginContainer = document.getElementById("login-container");
const appContainer = document.getElementById("app-container");
const loginForm = document.getElementById("login-form");
const passwordInput = document.getElementById("password");
const loginError = document.getElementById("login-error");
const btnLogout = document.getElementById("btn-logout");

const statusDot = document.getElementById("status-dot");
const statusText = document.getElementById("status-text");
const batteryDisplay = document.getElementById("battery-display");

const lastPingLabel = document.getElementById("last-ping");
const gpsCoordsLabel = document.getElementById("gps-coords");
const gpsAccuracyLabel = document.getElementById("gps-accuracy");

const btnCapture = document.getElementById("btn-capture");
const cameraSelect = document.getElementById("camera-facing-select");
const captureStatus = document.getElementById("capture-status");

const alarmCard = document.getElementById("alarm-card");
const btnAlarm = document.getElementById("btn-alarm");
const btnAlarmText = document.getElementById("btn-alarm-text");

const galleryContainer = document.getElementById("gallery-container");
const galleryEmptyState = document.getElementById("gallery-empty-state");

const lightbox = document.getElementById("lightbox");
const lightboxImg = document.getElementById("lightbox-img");
const lightboxClose = document.getElementById("lightbox-close");
const lightboxFacing = document.getElementById("lightbox-facing");
const lightboxTime = document.getElementById("lightbox-time");
const lightboxDelete = document.getElementById("lightbox-delete");
const deviceSelector = document.getElementById("device-selector");

// 1. AUTHENTICATION FLOW
function getSessionToken() {
    return localStorage.getItem("dashboard_token");
}

function checkAuth() {
    const token = getSessionToken();
    if (!token) {
        showLogin();
    } else {
        showDashboard();
    }
}

function showLogin() {
    loginContainer.classList.remove("hidden");
    appContainer.classList.add("hidden");
    stopStatusChecker();
    if (ws) {
        ws.close();
    }
}

function showDashboard() {
    loginContainer.classList.add("hidden");
    appContainer.classList.remove("hidden");
    initApp();
}

loginForm.addEventListener("submit", async (e) => {
    e.preventDefault();
    loginError.classList.add("hidden");
    
    const password = passwordInput.value;
    try {
        const response = await fetch(`${API_BASE}/auth/dashboard`, {
            method: "POST",
            headers: { "Content-Type": "application/json" },
            body: JSON.stringify({ password })
        });
        
        const data = await response.json();
        if (response.ok && data.token) {
            localStorage.setItem("dashboard_token", data.token);
            passwordInput.value = "";
            showDashboard();
        } else {
            loginError.textContent = data.message || "Invalid password";
            loginError.classList.remove("hidden");
        }
    } catch (err) {
        loginError.textContent = "Connection error. Make sure server is running.";
        loginError.classList.remove("hidden");
    }
});

btnLogout.addEventListener("click", () => {
    localStorage.removeItem("dashboard_token");
    showLogin();
});

// 2. DASHBOARD INITIALIZATION
async function initApp() {
    initMap();
    await loadDevice();
    startStatusChecker();
}

function initMap() {
    if (map) return;
    
    // Default coordinates (Jakarta) if history empty
    map = L.map('map', {
        zoomControl: true,
        attributionControl: false
    }).setView([-6.2088, 106.8456], 13);
    
    // Premium Dark Theme Map Tiles (CartoDB Dark Matter)
    L.tileLayer('https://{s}.basemaps.cartocdn.com/dark_all/{z}/{x}/{y}{r}.png', {
        maxZoom: 20
    }).addTo(map);

    pathLine = L.polyline([], {
        color: '#3FC6B0',
        weight: 3,
        opacity: 0.8,
        dashArray: '5, 10'
    }).addTo(map);
}

async function loadDevice() {
    try {
        statusText.textContent = "Fetching devices...";
        const response = await fetch(`${API_BASE}/auth/devices`, {
            headers: { "Authorization": `Bearer ${getSessionToken()}` }
        });
        
        if (response.status === 401) {
            showLogin();
            return;
        }
        
        statusText.textContent = `Response: ${response.status}`;
        const text = await response.text();
        statusText.textContent = `Parsing JSON...`;
        
        let devices;
        try {
            devices = JSON.parse(text);
        } catch (e) {
            statusText.textContent = `JSON Error: ${e.message}. Text: ${text.substring(0, 20)}`;
            return;
        }

        if (devices && devices.length > 0) {
            // Populate device selector
            deviceSelector.innerHTML = "";
            devices.forEach(d => {
                const opt = document.createElement("option");
                opt.value = d.id;
                opt.textContent = `Device: ${d.id}`;
                deviceSelector.appendChild(opt);
            });
            
            // Set active device if not already set, or if not in list
            if (!activeDeviceId || !devices.find(d => d.id === activeDeviceId)) {
                activeDeviceId = devices[0].id;
                deviceSelector.value = activeDeviceId;
            } else {
                deviceSelector.value = activeDeviceId;
            }

            const activeDevice = devices.find(d => d.id === activeDeviceId) || devices[0];
            batteryDisplay.textContent = `${activeDevice.battery}%`;
            
            statusText.textContent = "Loading data...";
            // Initial data pull
            await Promise.all([
                loadLocationHistory(),
                loadPhotosGallery()
            ]);
            
            statusText.textContent = "Connecting WS...";
            // Connect to Real-time WebSockets
            connectWebSocket();
        } else {
            statusText.textContent = "No registered device";
            statusDot.className = "w-2.5 h-2.5 rounded-full bg-slate-500";
            deviceSelector.innerHTML = "<option>No Devices</option>";
        }
    } catch (err) {
        statusText.textContent = `Error: ${err.message}`;
        console.error("Failed to load device list:", err);
    }
}

// Device Switcher Listener
deviceSelector.addEventListener("change", async (e) => {
    activeDeviceId = e.target.value;
    
    // Clear Map History
    locationHistory = [];
    pathLine.setLatLngs([]);
    if (deviceMarker) {
        map.removeLayer(deviceMarker);
        deviceMarker = null;
    }
    
    // Disconnect old WS
    if (ws) {
        ws.close();
        ws = null;
    }
    
    // Reload UI for new device
    statusText.textContent = "Switching device...";
    batteryDisplay.textContent = "--%";
    gpsCoordsLabel.textContent = "--, --";
    gpsAccuracyLabel.textContent = "--";
    lastPingLabel.textContent = "--";
    
    await Promise.all([
        loadLocationHistory(),
        loadPhotosGallery()
    ]);
    
    connectWebSocket();
});

// 3. LOAD DATA
async function loadLocationHistory() {
    if (!activeDeviceId) return;
    try {
        const response = await fetch(`${API_BASE}/location/history?deviceId=${activeDeviceId}`, {
            headers: { "Authorization": `Bearer ${getSessionToken()}` }
        });
        if (response.ok) {
            const history = await response.json();
            locationHistory = history;
            if (history.length > 0) {
                const latest = history[0];
                updateLocationUI(latest.lat, latest.lng, latest.accuracy, latest.timestamp);
                
                // Update map coordinates path
                const points = history.map(loc => [loc.lat, loc.lng]).reverse();
                pathLine.setLatLngs(points);
                
                // Set current marker
                updateMapMarker(latest.lat, latest.lng);
                map.panTo([latest.lat, latest.lng]);
            }
        }
    } catch (err) {
        console.error("Error loading location history:", err);
    }
}

async function loadPhotosGallery() {
    if (!activeDeviceId) return;
    try {
        const response = await fetch(`${API_BASE}/capture/list?deviceId=${activeDeviceId}`, {
            headers: { "Authorization": `Bearer ${getSessionToken()}` }
        });
        if (response.ok) {
            const photos = await response.json();
            renderGallery(photos);
        }
    } catch (err) {
        console.error("Error loading photos:", err);
    }
}

function renderGallery(photos) {
    if (photos && photos.length > 0) {
        galleryEmptyState.classList.add("hidden");
        // Clear all except empty state
        const items = galleryContainer.querySelectorAll('.gallery-item');
        items.forEach(el => el.remove());
        
        photos.forEach(photo => {
            const photoEl = document.createElement("div");
            photoEl.className = "gallery-item shrink-0 w-32 h-24 bg-slate-800 border border-slate-700 hover:border-teal-accent rounded-lg overflow-hidden cursor-pointer relative transition duration-200 group";
            
            const photoUrl = `${API_BASE}/capture/view/${photo.filePath}`;
            const timeStr = formatTime(photo.timestamp);
            
            photoEl.innerHTML = `
                <img src="${photoUrl}" alt="Capture" class="w-full h-full object-cover">
                <div class="absolute inset-0 bg-gradient-to-t from-black/80 via-transparent to-transparent opacity-0 group-hover:opacity-100 transition-opacity flex flex-col justify-end p-1.5 text-[9px] font-mono">
                    <span class="text-teal-accent uppercase font-bold">${photo.cameraFacing}</span>
                    <span class="text-slate-400">${timeStr}</span>
                </div>
            `;
            
            photoEl.addEventListener("click", () => {
                openLightbox(photoUrl, photo.cameraFacing, photo.timestamp, photo.filePath);
            });
            
            galleryContainer.appendChild(photoEl);
        });
    } else {
        galleryEmptyState.classList.remove("hidden");
    }
}

// 4. WEBSOCKET REALTIME CONNECTION
function connectWebSocket() {
    if (ws) {
        ws.close();
    }
    
    const wsProto = window.location.protocol === "https:" ? "wss:" : "ws:";
    const wsUrl = `${wsProto}//${window.location.host}/ws/dashboard?deviceId=${activeDeviceId}&token=${getSessionToken()}`;
    
    ws = new WebSocket(wsUrl);
    
    ws.onopen = () => {
        console.log("WebSocket Dashboard connected");
        // Wait for actual device ping to show online
    };
    
    ws.onmessage = (event) => {
        const data = JSON.parse(event.data);
        if (data.type === "status") {
            setOnlineStatus(true);
            batteryDisplay.textContent = `${data.battery}%`;
            
            // Adjust battery indicator style/color
            if (data.battery <= 20) {
                batteryDisplay.className = "text-red-500 font-bold font-mono";
            } else if (data.battery <= 50) {
                batteryDisplay.className = "text-amber-accent font-bold font-mono";
            } else {
                batteryDisplay.className = "text-teal-accent font-bold font-mono";
            }
            
            updateLocationUI(data.lat, data.lng, data.accuracy, data.timestamp);
            updateMapMarker(data.lat, data.lng);
            
            // Prepend point to path line
            const currentPath = pathLine.getLatLngs();
            currentPath.push([data.lat, data.lng]);
            pathLine.setLatLngs(currentPath);
            map.panTo([data.lat, data.lng]);
            
            lastPingTime = Date.now();
        } else if (data.type === "capture") {
            // New photo uploaded
            captureStatus.textContent = "Foto baru diunggah!";
            setTimeout(() => { captureStatus.textContent = ""; }, 3000);
            loadPhotosGallery();
        } else if (data.type === "offline") {
            setOnlineStatus(false);
            statusText.textContent = "Offline (Device Disconnected)";
        }
    };
    
    ws.onclose = () => {
        console.log("WebSocket connection closed");
        setOnlineStatus(false);
        // Retry connection in 5 seconds
        setTimeout(connectWebSocket, 5000);
    };
    
    ws.onerror = (err) => {
        console.error("WebSocket error:", err);
        setOnlineStatus(false);
    };
}

// 5. COMMAND TRIGGERS
btnCapture.addEventListener("click", () => {
    if (!ws || ws.readyState !== WebSocket.OPEN) {
        captureStatus.className = "text-xs text-red-400 text-center font-mono";
        captureStatus.textContent = "Command gagal terkirim — device sedang offline.";
        return;
    }
    
    const camera = cameraSelect.value;
    const command = {
        command: "capture",
        camera: camera
    };
    
    ws.send(JSON.stringify(command));
    captureStatus.className = "text-xs text-slate-400 text-center font-mono";
    captureStatus.textContent = `Mengirim command capture (${camera})...`;
});

btnAlarm.addEventListener("click", () => {
    if (!ws || ws.readyState !== WebSocket.OPEN) {
        alert("Command gagal terkirim — device sedang offline.");
        return;
    }
    
    if (!isRinging) {
        // Trigger Ring
        ws.send(JSON.stringify({ command: "ring" }));
        setAlarmState(true);
    } else {
        // Trigger Stop Ring
        ws.send(JSON.stringify({ command: "stop_ring" }));
        setAlarmState(false);
    }
});

function setAlarmState(active) {
    isRinging = active;
    if (active) {
        btnAlarmText.textContent = "Stop Alarm";
        alarmCard.className = "bg-amber-accent/10 border border-amber-accent rounded-xl p-4 space-y-3 transition-colors duration-300 pulse-alarm";
        btnAlarm.className = "w-full bg-amber-accent text-charcoal font-bold py-3 rounded-lg active:scale-95 transition flex items-center justify-center space-x-2";
    } else {
        btnAlarmText.textContent = "Bunyikan HP";
        alarmCard.className = "bg-charcoal/50 border border-slate-800 rounded-xl p-4 space-y-3 transition-colors duration-300";
        btnAlarm.className = "w-full bg-red-500/10 border border-red-500/50 hover:bg-red-500/20 text-red-400 font-bold py-3 rounded-lg active:scale-95 transition flex items-center justify-center space-x-2";
    }
}

// 6. UI UPDATES
function setOnlineStatus(online) {
    if (online) {
        statusDot.className = "w-2.5 h-2.5 rounded-full bg-teal-accent pulse-online";
        statusText.textContent = "ONLINE";
        statusText.className = "text-teal-accent font-bold tracking-wider";
        lastPingTime = Date.now();
    } else {
        statusDot.className = "w-2.5 h-2.5 rounded-full bg-amber-accent";
        statusText.textContent = "OFFLINE";
        statusText.className = "text-amber-accent font-bold tracking-wider";
    }
}

function updateLocationUI(lat, lng, accuracy, timestamp) {
    gpsCoordsLabel.textContent = `${lat.toFixed(6)}, ${lng.toFixed(6)}`;
    gpsAccuracyLabel.textContent = `${accuracy.toFixed(1)}m`;
    lastPingLabel.textContent = formatTime(timestamp);
}

function updateMapMarker(lat, lng) {
    if (!map) return;
    
    if (deviceMarker) {
        deviceMarker.setLatLng([lat, lng]);
        deviceMarker.setTooltipContent(`Device: ${activeDeviceId}`);
    } else {
        const pulseIcon = L.divIcon({
            className: 'custom-div-icon',
            html: "<div class='w-5 h-5 rounded-full bg-teal-accent border-2 border-white flex items-center justify-center pulse-online shadow-md'><div class='w-2.5 h-2.5 rounded-full bg-charcoal'></div></div>",
            iconSize: [20, 20],
            iconAnchor: [10, 10]
        });
        
        deviceMarker = L.marker([lat, lng], { icon: pulseIcon }).addTo(map);
        deviceMarker.bindTooltip(`Device: ${activeDeviceId}`, {
            permanent: true,
            direction: 'right',
            className: 'bg-charcoal border border-slate-700 text-teal-accent text-xs font-mono px-2 py-1 ml-2'
        }).openTooltip();
    }
}

// Check offline status periodically based on ping timeout
function startStatusChecker() {
    stopStatusChecker();
    statusCheckerInterval = setInterval(() => {
        if (lastPingTime && Date.now() - lastPingTime > 60000) { // 1 minute without status frame
            setOnlineStatus(false);
            
            // Format nice offline banner description
            if (locationHistory.length > 0) {
                const latest = locationHistory[0];
                const lastTimeStr = formatTime(latest.timestamp);
                statusText.textContent = `Offline. Terakhir terlihat ${lastTimeStr}`;
            }
        }
    }, 15000);
}

function stopStatusChecker() {
    if (statusCheckerInterval) {
        clearInterval(statusCheckerInterval);
        statusCheckerInterval = null;
    }
}

// 7. LIGHTBOX UTILS
let activeLightboxFilename = null;

function openLightbox(url, facing, timestamp, filename) {
    lightboxImg.src = url;
    lightboxFacing.textContent = `CAMERA: ${facing}`;
    lightboxTime.textContent = `TIME: ${formatTime(timestamp)}`;
    activeLightboxFilename = filename;
    lightbox.classList.remove("hidden");
    // Force transition reflow
    setTimeout(() => {
        lightbox.classList.remove("opacity-0");
    }, 50);
}

function closeLightbox() {
    lightbox.classList.add("opacity-0");
    setTimeout(() => {
        lightbox.classList.add("hidden");
        activeLightboxFilename = null;
    }, 300);
}

lightboxClose.addEventListener("click", closeLightbox);
lightbox.addEventListener("click", (e) => {
    if (e.target === lightbox || e.target === lightbox.querySelector("div")) {
        closeLightbox();
    }
});

lightboxDelete.addEventListener("click", async () => {
    if (!activeLightboxFilename) return;
    
    if (!confirm("Are you sure you want to delete this photo?")) return;
    
    lightboxDelete.disabled = true;
    lightboxDelete.classList.add("opacity-50");
    
    try {
        const response = await fetch(`${API_BASE}/capture/delete/${activeLightboxFilename}`, {
            method: 'DELETE',
            headers: { "Authorization": `Bearer ${getSessionToken()}` }
        });
        
        if (response.ok) {
            closeLightbox();
            loadPhotosGallery(); // Refresh gallery
        } else {
            const err = await response.json();
            alert(`Failed to delete: ${err.message || response.statusText}`);
        }
    } catch (err) {
        alert(`Error deleting photo: ${err.message}`);
    } finally {
        lightboxDelete.disabled = false;
        lightboxDelete.classList.remove("opacity-50");
    }
});

// 8. HELPERS
function formatTime(timestamp) {
    if (!timestamp) return "--";
    const date = new Date(timestamp);
    return date.toLocaleString();
}

// Run checks
checkAuth();
