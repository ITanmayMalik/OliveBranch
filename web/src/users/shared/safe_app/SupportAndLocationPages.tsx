// Safe-app users: provides staff requests, support directories, and browser location.
import { useWalkthroughAction } from "./WalkthroughCoachmark";
import { useEffect, useRef, useState } from "react";
import { FadedMap, type MapHandle } from "../FadedMap";
import { MapFrame, MapSearchField, MapSheet, MapZoomButtons, type SheetSnap } from "../MapFrame";
import { distanceAway, usePlaceSearch, type Place } from "../../../services/PlaceSearchService";
import {
  HeartHandshake,
  LocateFixed,
  MapPin,
} from "lucide-react";
import { Button } from "../../../components/SharedComponents";
import {
  accounts,
  cloudMode,
  firebase,
} from "../../../services/AccountService";
import { useSession } from "../../../session/SessionProvider";
import { ShapeMark } from "./ShapeMark";
import { SupportWaitNotice, unansweredSince } from "./SupportWait";
import {
  prepareSupportTickets,
  subscribeConversations,
  type Conversation,
} from "../../../services/MessagingService";

export { DocumentsPage } from "../../user/contacts_and_notes/UserDocumentsPage";

// Sends a signed-in support request to the protected Cloud Function.
async function callable<T>(name: string, data: unknown): Promise<T> {
  if (!cloudMode || !accounts.identity)
    throw new Error("Sign in to your shared account first.");
  const { functions } = await firebase();
  const { httpsCallable } = await import("firebase/functions");
  return (await httpsCallable(functions, name)(data)).data as T;
}

// Lets a user request, monitor, or cancel a staff support ticket.
export function StaffHelpPage() {
  const session = useSession();
  const [ticket, setTicket] = useState<{
    requested: boolean;
    staffName?: string;
    conversationId?: string;
    ticketNumber?: number;
    updatedAt?: number;
  } | null>(null);
  const [chat, setChat] = useState<Conversation>();

  useEffect(() => {
    const identity = accounts.identity;
    if (!cloudMode || !identity) return;
    let active = true;
    let stop: (() => void) | undefined;
    void prepareSupportTickets()
      .then(() => {
        if (!active) return undefined;
        return subscribeConversations(
          identity.uid,
          (conversations) => {
            if (!active) return;
            const openSupport = conversations.find(
              (c) => c.type === "SUPPORT" && !c.closedAt && c.supportOrigin !== "PLAN_CONSULT",
            );
            setChat(openSupport);
            if (openSupport) {
              setTicket({
                requested: true,
                conversationId: openSupport.id,
                ticketNumber: openSupport.ticketNumber,
                staffName: openSupport.staffUid
                  ? openSupport.participantUsernames[openSupport.staffUid] || "Olive Staff"
                  : undefined,
              });
            }
          },
          () => undefined,
        );
      })
      .then((cleanup) => {
        if (!cleanup) return;
        if (active) stop = cleanup;
        else cleanup();
      })
      .catch(() => undefined);
    return () => {
      active = false;
      stop?.();
    };
  }, []);

  return (
    <section className="panel safe-feature-page staff-help-card">
      <ShapeMark shape="flower" tint="sky" solid>
        <HeartHandshake size={28} />
      </ShapeMark>
      <div className="staff-help-copy">
        <h2>{ticket?.requested && ticket.ticketNumber !== undefined
          ? `Support Ticket #${ticket.ticketNumber}` : "Request help from staff"}</h2>
        <p>Opens a private chat. Your safety plan is not shared.</p>
      </div>
      {ticket?.requested ? (
        <>
          <p className="staff-help-state">
            <strong>
              {ticket.staffName
                ? "Olive Staff is assigned."
                : "Looking for an available staff member…"}
            </strong>
          </p>
          {/* With staff assigned, the chat itself knows whether they answered. */}
          {!ticket.staffName && (
            <SupportWaitNotice since={chat ? unansweredSince(chat) : ticket.updatedAt ?? 0} />
          )}
          <div className="staff-help-actions">
            <Button onClick={() => {
              if (ticket.conversationId && accounts.identity) {
                session.setRequestedConversation({ id: ticket.conversationId, uid: accounts.identity.uid });
              }
              session.setPage("Messages");
            }}>
              {ticket.ticketNumber !== undefined ? `Support Ticket #${ticket.ticketNumber}` : "Open support ticket"}
            </Button>
            <Button
              variant="quiet"
              onClick={() =>
                void session.perform(async () => {
                  const result = await callable<{ ticket: typeof ticket }>(
                    "staffSupportRequest",
                    { action: "stop", conversationId: ticket.conversationId },
                  );
                  setTicket(result.ticket);
                })
              }
            >
              Cancel request
            </Button>
          </div>
        </>
      ) : (
        <div className="staff-help-actions">
          <Button
            disabled={session.busy}
            onClick={() =>
              void session.perform(async () => {
                const result = await callable<{ ticket: typeof ticket }>(
                  "staffSupportRequest",
                  { action: "request" },
                );
                setTicket(result.ticket);
              })
            }
          >
            Request help from staff
          </Button>
        </div>
      )}
    </section>
  );
}

type Position = { latitude: number; longitude: number; accuracy: number };
// Shows the browser's current location and finds places. Nothing here starts live sharing.
export function LocationPage() {
  const touring = Boolean(useWalkthroughAction().stepId);
  const session = useSession();
  const map = useRef<MapHandle | null>(null);
  const [position, setPosition] = useState<Position | null>(null);
  const [locating, setLocating] = useState(false);
  const [error, setError] = useState("");
  const [query, setQuery] = useState("");
  const [place, setPlace] = useState<Place | null>(null);
  const [snap, setSnap] = useState<SheetSnap>("peek");
  const searching = !place && query.trim().length >= 2;
  const search = usePlaceSearch(searching ? query : "");
  // Asks the browser for a fresh GPS reading and displays its accuracy.
  const locate = () => {
    if (touring) return;
    const fail = (message: string) => {
      setLocating(false);
      setError(message);
      setSnap("half");
    };
    setError("");
    if (typeof navigator === "undefined" || !navigator.geolocation) {
      fail("Location services are not available in this browser.");
      return;
    }
    setLocating(true);
    navigator.geolocation.getCurrentPosition(
      ({ coords }) => {
        const next = {
          latitude: coords.latitude,
          longitude: coords.longitude,
          accuracy: coords.accuracy,
        };
        setLocating(false);
        setPosition(next);
        map.current?.centerOn(next);
      },
      () => fail("Location is unavailable. Allow location for this site, then try again."),
      { enableHighAccuracy: true, timeout: 15000, maximumAge: 5000 },
    );
  };
  useEffect(locate, [touring]);

  const type = (value: string) => {
    setPlace(null);
    setQuery(value);
    setSnap(value.trim().length >= 2 ? "full" : "peek");
  };
  const choose = (next: Place) => {
    setPlace(next);
    setQuery(next.label);
    setSnap("half");
  };
  const title = searching ? "Results" : place ? "Selected place" : "Your location";
  const note = searching
    ? search.status === "ready"
      ? `${search.places.length} found`
      : search.status === "error" ? "Search unavailable" : "Searching…"
    : place
      ? position && distanceAway(position, place)
      : position
        ? `Accuracy about ${Math.round(position.accuracy)} m · ${position.latitude.toFixed(4)}, ${position.longitude.toFixed(4)}`
        : locating ? "Finding your location…" : "Not found yet";

  return (
    <section className="safe-feature-page map-page">
      <MapFrame
        onQuickExit={session.profile?.role === "USER" ? session.quickExit : undefined}
        map={
          <FadedMap
            className="map-canvas"
            label="Current location map"
            current={position ?? undefined}
            selected={place ?? undefined}
            selectedLabel={place?.label}
            handle={map}
          />
        }
        search={
          <MapSearchField
            label="Search for a place"
            placeholder="Search here"
            value={query}
            onChange={type}
            onEnter={() => {
              if (searching && search.status === "ready" && search.places[0]) choose(search.places[0]);
            }}
          />
        }
        controls={
          <>
            <button
              type="button"
              className="map-button"
              aria-label="Update location"
              title="Update location"
              aria-busy={locating}
              disabled={touring || locating}
              onClick={locate}
            >
              <LocateFixed size={20} aria-hidden="true" />
            </button>
            <MapZoomButtons
              onZoomIn={() => map.current?.zoomIn()}
              onZoomOut={() => map.current?.zoomOut()}
            />
          </>
        }
        sheet={
          <MapSheet title={title} note={note && <span role="status">{note}</span>} snap={snap} onSnap={setSnap}>
            {error && (
              <p role="alert" className="form-error">
                {error}
              </p>
            )}
            {searching ? (
              search.status === "error" ? (
                <p>Search is not available right now. The map still works.</p>
              ) : search.status === "ready" && search.places.length === 0 ? (
                <p>No places found</p>
              ) : (
                <ul className="map-results" aria-label="Places">
                  {search.places.map((item, index) => (
                    <li key={`${index}:${item.latitude}:${item.longitude}`}>
                      <button type="button" onClick={() => choose(item)}>
                        <MapPin size={20} aria-hidden="true" />
                        <span>
                          <strong>{item.label}</strong>
                          {position && <small>{distanceAway(position, item)}</small>}
                        </span>
                      </button>
                    </li>
                  ))}
                </ul>
              )
            ) : place ? (
              <div className="map-place">
                <h3>{place.label}</h3>
                <div className="toolbar-actions">
                  <Button variant="outline" onClick={() => map.current?.centerOn(place)}>
                    Show on map
                  </Button>
                  <Button variant="outline" onClick={() => type("")}>
                    Close
                  </Button>
                </div>
              </div>
            ) : (
              <p>Use the phone app for directions and live sharing.</p>
            )}
          </MapSheet>
        }
      />
    </section>
  );
}
